// One-way, non-destructive GitHub -> GitLab synchronization. Node.js 24; no dependencies.
import { createHash } from 'node:crypto';
import { execFileSync } from 'node:child_process';
import { mkdtemp, writeFile, rm, appendFile } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join, resolve } from 'node:path';
import { pathToFileURL } from 'node:url';

const REPOSITORY = 'NiToot/RearCharge';
const PROJECT_ID = '89748130';
const GITLAB_REPOSITORY = 'https://gitlab.com/yodo.nitoot/RearCharge.git';
const PACKAGE = 'github-release-assets';
const hash = data => createHash('sha256').update(data).digest('hex');
const encode = encodeURIComponent;

export async function request(url, options = {}) {
  const { fetchImpl = fetch, sleep = ms => new Promise(r => setTimeout(r, ms)), ...init } = options;
  const method = init.method || 'GET';
  // Reads can retry; writes are reconciled on the next run instead of duplicated.
  const attempts = method === 'GET' ? 4 : 1;
  for (let attempt = 0; attempt < attempts; attempt++) {
    let current = new URL(url);
    const headers = new Headers(init.headers);
    let response;
    try {
      for (let redirects = 0; redirects <= 5; redirects++) {
        if (current.protocol !== 'https:') throw new Error('Only HTTPS destinations are allowed');
        response = await fetchImpl(current.href, {
          ...init, headers, redirect: 'manual', signal: AbortSignal.timeout(180_000),
        });
        if (![301, 302, 303, 307, 308].includes(response.status)) break;
        if (method !== 'GET' || redirects === 5) throw new Error('Unexpected API redirect');
        const destination = new URL(response.headers.get('location'), current);
        if (destination.origin !== current.origin) {
          headers.delete('authorization');
          headers.delete('private-token');
        }
        await response.body?.cancel();
        current = destination;
      }
    } catch (error) {
      if (attempt + 1 === attempts) throw new Error(`Request failed: ${method} ${new URL(url).pathname}`, { cause: error });
      await sleep(1000 * 2 ** attempt);
      continue;
    }
    if (response.ok || (method === 'GET' && response.status === 404)) return response;
    if ((response.status === 429 || response.status >= 500) && attempt + 1 < attempts) {
      const retry = Number(response.headers.get('retry-after'));
      await response.body?.cancel();
      await sleep(Math.min(60_000, Math.max(1000 * 2 ** attempt, (retry || 0) * 1000)));
      continue;
    }
    // Do not include server bodies, URLs with queries, or credentials in CI logs.
    throw new Error(`HTTP ${response.status}: ${method} ${new URL(url).pathname}`);
  }
}

export async function paginate(url, api) {
  const items = [];
  for (let page = 1; ; page++) {
    const target = new URL(url);
    target.searchParams.set('per_page', '100');
    target.searchParams.set('page', String(page));
    const response = await api(target.href);
    if (!response.ok) throw new Error(`Cannot list ${target.pathname}: HTTP ${response.status}`);
    const batch = await response.json();
    if (!Array.isArray(batch)) throw new Error(`Expected a list from ${target.pathname}`);
    items.push(...batch);
    if (batch.length < 100) return items;
  }
}

const jsonBody = (method, data) => ({
  method, headers: { 'content-type': 'application/json' }, body: JSON.stringify(data),
});

export async function syncReleases({ repository = REPOSITORY, projectId = PROJECT_ID, api, log = console.log }) {
  const github = `https://api.github.com/repos/${repository}`;
  const gitlab = `https://gitlab.com/api/v4/projects/${encode(projectId)}`;
  const releases = await paginate(`${github}/releases`, api);
  const packages = await paginate(`${gitlab}/packages?package_type=generic&package_name=${PACKAGE}`, api);
  let releaseCount = 0;
  let assetCount = 0;
  let uploadedCount = 0;
  for (const release of releases.filter(item => !item.draft)) {
    const assets = await paginate(`${github}/releases/${release.id}/assets`, api);
    const links = [];
    let description = release.body || '';
    for (const asset of assets) {
      if (asset.state !== 'uploaded') continue;
      if (!asset.name || /[\\/]/.test(asset.name) || asset.name === '.' || asset.name === '..') {
        throw new Error(`Unsafe asset filename for asset ${asset.id}`);
      }
      let digest = /^sha256:([a-f0-9]{64})$/i.exec(asset.digest || '')?.[1].toLowerCase();
      let data;
      const download = async () => {
        const response = await api(asset.browser_download_url);
        if (!response.ok) throw new Error(`Cannot download asset ${asset.id}: HTTP ${response.status}`);
        const bytes = Buffer.from(await response.arrayBuffer());
        if (bytes.length !== asset.size) throw new Error(`Size mismatch for asset ${asset.id}`);
        if (digest && hash(bytes) !== digest) throw new Error(`SHA-256 mismatch for asset ${asset.id}`);
        return bytes;
      };
      if (!digest) { data = await download(); digest = hash(data); }
      // GitHub can rename an asset without changing its ID or digest.
      const version = `${release.id}.${asset.id}.${digest.slice(0, 16)}.${hash(asset.name).slice(0, 16)}`;
      const url = `${gitlab}/packages/generic/${PACKAGE}/${version}/${encode(asset.name)}`;
      const existing = packages.filter(item => item.name === PACKAGE && item.version === version);
      let verified = false;
      for (const pkg of existing) {
        const files = await paginate(`${gitlab}/packages/${pkg.id}/package_files`, api);
        verified ||= files.some(file => file.file_name === asset.name && file.size === asset.size && file.file_sha256 === digest);
      }
      if (!verified) {
        if (existing.length) throw new Error(`Existing GitLab package checksum differs for asset ${asset.id}`);
        data ||= await download();
        const uploaded = await api(url, { method: 'PUT', headers: { 'content-type': 'application/octet-stream' }, body: data });
        if (!uploaded.ok) throw new Error(`Upload failed for asset ${asset.id}: HTTP ${uploaded.status}`);
        // Verify bytes returned by GitLab before exposing the download link.
        const check = await api(url);
        if (!check.ok || hash(Buffer.from(await check.arrayBuffer())) !== digest) {
          throw new Error(`GitLab SHA-256 verification failed for asset ${asset.id}`);
        }
        uploadedCount++;
      }
      description = description.split(asset.browser_download_url).join(url);
      links.push({ name: asset.name, url, link_type: 'package' });
      assetCount++;
      log(`${release.tag_name}: ${asset.name} ${verified ? 'verified existing' : 'uploaded and verified'}`);
    }
    const releaseUrl = `${gitlab}/releases/${encode(release.tag_name)}`;
    const metadata = {
      name: `${release.name || release.tag_name}${release.prerelease ? ' (Pre-release)' : ''}`,
      description: `${description}\n\n---\nSynced from [GitHub](${release.html_url}). GitHub is the source of truth.`,
      released_at: release.published_at,
    };
    const found = await api(releaseUrl);
    if (found.status === 404) {
      await api(`${gitlab}/releases`, jsonBody('POST', { tag_name: release.tag_name, ...metadata }));
    } else {
      const current = await found.json();
      const changed = current.name !== metadata.name || current.description !== metadata.description
        || Date.parse(current.released_at) !== Date.parse(metadata.released_at);
      if (changed) await api(releaseUrl, jsonBody('PUT', metadata));
    }
    const currentLinks = await paginate(`${releaseUrl}/assets/links`, api);
    for (const link of links) {
      const current = currentLinks.find(item => item.name === link.name);
      if (!current) await api(`${releaseUrl}/assets/links`, jsonBody('POST', link));
      else if (current.url !== link.url || current.link_type !== link.link_type) {
        await api(`${releaseUrl}/assets/links/${current.id}`, jsonBody('PUT', link));
      }
    }
    releaseCount++;
  }
  return { releases: releaseCount, assets: assetCount, uploaded: uploadedCount };
}

export async function mirrorSource({ directory, askpass, run = execFileSync }) {
  const options = { stdio: 'inherit', env: { ...process.env, GIT_TERMINAL_PROMPT: '0', GIT_ASKPASS: askpass } };
  run('git', ['-c', 'credential.helper=', 'clone', '--bare', `https://github.com/${REPOSITORY}.git`, directory], options);
  // A normal push rejects divergent branches and changed tags. Never prune or force.
  for (const refs of ['--all', '--tags']) {
    run('git', ['-C', directory, '-c', 'credential.helper=', 'push', '-o', 'ci.skip', GITLAB_REPOSITORY, refs], options);
  }
}

async function main() {
  if (!process.env.GITLAB_SYNC_TOKEN) throw new Error('Missing GitHub Actions secret GITLAB_SYNC_TOKEN');
  if (process.env.GITHUB_REPOSITORY !== REPOSITORY) throw new Error('This workflow is restricted to NiToot/RearCharge');
  const directory = await mkdtemp(join(tmpdir(), 'rearcharge-sync-'));
  try {
    const askpass = join(directory, 'askpass.sh');
    await writeFile(askpass, '#!/bin/sh\ncase "$1" in *https://gitlab.com*|*https://oauth2@gitlab.com*) ;; *) exit 1;; esac\ncase "$1" in *Username*) printf "%s\\n" "oauth2";; *) printf "%s\\n" "$GITLAB_SYNC_TOKEN";; esac\n', { mode: 0o700 });
    await mirrorSource({ directory: join(directory, 'source.git'), askpass });
    const api = (url, options = {}) => {
      const headers = new Headers(options.headers);
      const target = new URL(url);
      if (target.origin === 'https://api.github.com') {
        headers.set('accept', 'application/vnd.github+json');
        headers.set('X-GitHub-Api-Version', '2022-11-28');
        if (process.env.GITHUB_TOKEN) headers.set('authorization', `Bearer ${process.env.GITHUB_TOKEN}`);
      } else if (target.origin === 'https://gitlab.com' && target.pathname.startsWith('/api/v4/')) {
        headers.set('PRIVATE-TOKEN', process.env.GITLAB_SYNC_TOKEN);
      }
      return request(url, { ...options, headers });
    };
    const result = await syncReleases({ api });
    const summary = `GitLab sync: branches and tags pushed; ${result.releases} releases, ${result.assets} assets checked, ${result.uploaded} uploaded.\n`;
    console.log(summary);
    if (process.env.GITHUB_STEP_SUMMARY) await appendFile(process.env.GITHUB_STEP_SUMMARY, summary);
  } finally {
    await rm(directory, { recursive: true, force: true });
  }
}

if (process.argv[1] && import.meta.url === pathToFileURL(resolve(process.argv[1])).href) {
  main().catch(error => { console.error(error.message); process.exitCode = 1; });
}
