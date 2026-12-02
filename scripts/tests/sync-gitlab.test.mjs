import test from 'node:test';
import assert from 'node:assert/strict';
import { createHash } from 'node:crypto';
import { request, paginate, syncReleases, mirrorSource } from '../sync-gitlab.mjs';

const sha = data => createHash('sha256').update(data).digest('hex');
const json = (data, status = 200) => new Response(JSON.stringify(data), { status });

test('credentials are removed on cross-origin download redirects', async () => {
  const calls = [];
  const response = await request('https://gitlab.com/file', {
    headers: { 'PRIVATE-TOKEN': 'secret', Authorization: 'Bearer secret' },
    fetchImpl: async (url, options) => {
      calls.push({ url, headers: new Headers(options.headers) });
      return calls.length === 1
        ? new Response(null, { status: 302, headers: { location: 'https://storage.example/file' } })
        : new Response('apk');
    },
  });
  assert.equal(await response.text(), 'apk');
  assert.equal(calls[1].headers.has('private-token'), false);
  assert.equal(calls[1].headers.has('authorization'), false);
});

test('GET retries transient errors, but a POST is never blindly repeated', async () => {
  let count = 0;
  const fetchImpl = async () => ++count < 3 ? json({}, 503) : json([]);
  await request('https://example.com', { fetchImpl, sleep: async () => {} });
  assert.equal(count, 3);
  count = 0;
  await assert.rejects(request('https://example.com', {
    method: 'POST', fetchImpl, sleep: async () => {},
  }), /503/);
  assert.equal(count, 1);
});

test('pagination reads beyond the first page', async () => {
  const pages = await paginate('https://example.com/items', async url => {
    const page = new URL(url).searchParams.get('page');
    return json(page === '1' ? Array.from({ length: 100 }, (_, i) => i) : [100]);
  });
  assert.equal(pages.length, 101);
});

function fakeApis({ badDigest = false } = {}) {
  const data = Buffer.from('signed apk bytes');
  const digest = sha(data);
  const release = {
    id: 10, tag_name: 'v1.0', name: 'Version 1', draft: false, prerelease: true,
    published_at: '2026-12-02T00:00:00Z', html_url: 'https://github.com/test/repo/releases/tag/v1.0',
    body: 'Download https://github.com/test/repo/releases/download/v1.0/app.apk',
  };
  const asset = {
    id: 20, name: 'app.apk', state: 'uploaded', size: data.length,
    digest: `sha256:${badDigest ? '0'.repeat(64) : digest}`,
    browser_download_url: 'https://github.com/test/repo/releases/download/v1.0/app.apk',
  };
  const state = { packages: [], files: [], release: null, links: [], writes: [], downloads: 0 };
  const api = async (url, options = {}) => {
    const path = new URL(url).pathname;
    const method = options.method || 'GET';
    const body = options.body && typeof options.body === 'string' ? JSON.parse(options.body) : options.body;
    if (method !== 'GET') state.writes.push([method, path]);
    if (path === '/repos/test/repo/releases') return json([release, { ...release, id: 11, draft: true }]);
    if (path === '/repos/test/repo/releases/10/assets') return json([asset]);
    if (url === asset.browser_download_url) { state.downloads++; return new Response(data); }
    if (path.endsWith('/packages') && method === 'GET') return json(state.packages);
    if (path.endsWith('/package_files')) return json(state.files.filter(file => file.packageId === Number(path.split('/').at(-2))));
    if (path.includes('/packages/generic/') && method === 'GET') return new Response(data);
    if (path.includes('/packages/generic/') && method === 'PUT') {
      assert.deepEqual(Buffer.from(body), data);
      const packageId = state.packages.length + 1;
      state.packages.push({ id: packageId, name: 'github-release-assets', version: path.split('/').at(-2) });
      state.files.push({ packageId, file_name: decodeURIComponent(path.split('/').at(-1)), size: data.length, file_sha256: digest });
      return json({}, 201);
    }
    if (path.endsWith('/assets/links') && method === 'GET') return json(state.links);
    if (path.endsWith('/assets/links') && method === 'POST') {
      state.links.push({ id: state.links.length + 1, ...body }); return json(state.links.at(-1), 201);
    }
    if (path.endsWith('/releases') && method === 'POST') { state.release = body; return json(body, 201); }
    if (path.endsWith('/releases/v1.0')) {
      if (method === 'GET') return state.release ? json(state.release) : json({}, 404);
      state.release = { ...state.release, ...body }; return json(state.release);
    }
    throw new Error(`Unexpected request ${method} ${path}`);
  };
  return { state, api, asset };
}

test('copies release bytes and metadata, skips drafts, and a second run makes no writes', async () => {
  const { state, api } = fakeApis();
  const options = { repository: 'test/repo', projectId: '123', api, log: () => {} };
  await syncReleases(options);
  assert.equal(state.downloads, 1);
  assert.equal(state.packages.length, 1);
  assert.equal(state.links.length, 1);
  assert.match(state.links[0].url, /gitlab.com\/api\/v4\/projects\/123\/packages\/generic/);
  assert.match(state.release.name, /Pre-release/);
  assert.ok(state.release.description.includes(state.links[0].url));
  const writes = state.writes.length;
  await syncReleases(options);
  assert.equal(state.writes.length, writes);
  assert.equal(state.downloads, 1);
});

test('a corrupt download cannot become a GitLab release asset', async () => {
  const { state, api } = fakeApis({ badDigest: true });
  await assert.rejects(syncReleases({ repository: 'test/repo', projectId: '123', api, log: () => {} }), /SHA-256/);
  assert.deepEqual(state.writes, []);
});

test('renaming an existing asset keeps synchronization working and repeat runs do not write', async () => {
  const { state, api, asset } = fakeApis();
  const options = { repository: 'test/repo', projectId: '123', api, log: () => {} };
  await syncReleases(options);
  asset.name = 'renamed.apk';
  asset.browser_download_url = 'https://github.com/test/repo/releases/download/v1.0/renamed.apk';
  await syncReleases(options);
  assert.equal(state.packages.length, 2);
  assert.equal(state.links.filter(link => link.name === 'renamed.apk').length, 1);
  const writes = state.writes.length;
  await syncReleases(options);
  assert.equal(state.writes.length, writes);
});

test('source synchronization pushes heads and tags without force or pruning', async () => {
  const calls = [];
  await mirrorSource({ directory: '/tmp/repo.git', askpass: '/tmp/askpass',
    run: (command, args, options) => { calls.push({ command, args, options }); } });
  const pushes = calls.filter(call => call.args.includes('push'));
  assert.equal(pushes.length, 2);
  assert.ok(pushes.some(call => call.args.includes('--all')));
  assert.ok(pushes.some(call => call.args.includes('--tags')));
  assert.equal(calls.some(call => call.args.some(arg => /--force|--mirror|--prune/.test(arg))), false);
  assert.equal(pushes[0].options.env.GIT_ASKPASS, '/tmp/askpass');
});
