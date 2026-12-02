# GitHub → GitLab 自动同步 / Automatic synchronization

[简体中文](#简体中文) · [English](#english)

## 简体中文

源仓库：[NiToot/RearCharge](https://github.com/NiToot/RearCharge)

同步仓库：[yodo.nitoot/RearCharge](https://gitlab.com/yodo.nitoot/RearCharge)

运行记录：[Sync to GitLab](https://github.com/NiToot/RearCharge/actions/workflows/sync-gitlab.yml)

### 同步范围与触发方式

- GitHub 分支或标签推送后，复制所有分支和版本标签，保留提交历史。
- Release 发布或编辑后，复制标题、说明、发布时间及全部已上传附件，包括 APK、源码 ZIP、校验记录、使用说明和预览图。草稿跳过，预发布在标题中标记。
- 每小时第 17 分钟补查一次，也可在 Actions 页面手动运行，补齐发布后追加的附件或上次失败的操作。GitHub 调度可能延迟；附件单独上传没有对应的 Actions 触发事件。
- 附件实际保存到 GitLab Generic Package Registry，Release 提供 GitLab 下载链接。首次上传校验两端 SHA-256，后续按 GitHub 摘要与 GitLab 文件元数据跳过相同文件。GitHub 未提供摘要时，下载计算摘要。

这是**单向、非破坏性同步**。请在 GitHub 修改源码与发布内容。GitLab 分支出现独立提交、已有标签被移动时，正常 Git 推送会拒绝覆盖，并使任务失败。删除 GitHub 分支、标签、Release 或附件不会删除 GitLab 历史副本；需要删除时由维护者另行处理。附件替换后更新同名下载链接，旧文件保留。

### 凭据与维护

在 GitHub 仓库 **Settings → Secrets and variables → Actions** 配置 `GITLAB_SYNC_TOKEN`。使用 GitLab 细粒度个人访问令牌，资源范围仅限 `yodo.nitoot/RearCharge`：

| 资源 | 权限 |
| --- | --- |
| Code | Download、Push |
| Package | Read、Create |
| Release | Read、Create、Update |
| Release Link | Read、Create、Update |

令牌不写入代码、Git remote URL 或发布附件，不需要 APK 签名密钥。同步工作流只授予 GitHub `contents: read`，不在 PR 中使用同步凭据，非 PR 运行从 `main` 检出脚本。下载重定向到其他域名时移除授权头。

令牌到期或撤销后需更新同名 Secret，再手动运行工作流。公开仓库连续 60 天无活动可能被 GitHub 停用定时任务，此时需要重新启用；推送和 Release 触发也依赖 Actions 保持启用。失败可在运行记录中查看并重试，工作流不会自动强制推送或删除数据。

脚本测试（Node.js 24，无第三方依赖）：

```sh
node --test scripts/tests/sync-gitlab.test.mjs
```

## English

Source: [NiToot/RearCharge](https://github.com/NiToot/RearCharge)

Destination: [yodo.nitoot/RearCharge](https://gitlab.com/yodo.nitoot/RearCharge)

Logs and manual runs: [Sync to GitLab](https://github.com/NiToot/RearCharge/actions/workflows/sync-gitlab.yml)

Branch/tag pushes synchronize all source branches and tags with their history. Publishing or editing a release synchronizes its title, notes, publication date and all uploaded attachments, including signed APKs. Drafts are skipped; prereleases are labeled in the title. An hourly reconciliation at minute 17 catches late attachments and retries incomplete work. Schedules may be delayed; uploading an attachment alone does not trigger an Actions event.

Files are copied into GitLab's Generic Package Registry and linked from its releases. Uploads are SHA-256 verified by downloading them back. Subsequent runs compare GitHub digests with GitLab package metadata and skip matching files. If GitHub supplies no digest, the script downloads the source file to calculate it.

Synchronization is one-way and non-destructive. Edit source and releases on GitHub. Divergent GitLab branches and changed tags fail rather than being overwritten. Deleting a source branch, tag, release or attachment does not delete the GitLab copy. Replacing an asset updates its same-named release link while retaining the old package file.

Configure the repository Actions secret `GITLAB_SYNC_TOKEN` with a GitLab fine-grained personal access token restricted to this project: **Code Download/Push; Package Read/Create; Release Read/Create/Update; Release Link Read/Create/Update**. No APK signing key is needed. Tokens are not stored in source files or remote URLs. The GitHub token has read-only contents permission, PRs cannot use the sync secret, and authenticated headers are stripped on cross-origin download redirects.

Renew the secret when the token expires or is revoked, then run the workflow manually. GitHub may disable schedules after 60 days without activity in a public repository; re-enable them when necessary. Failed runs remain visible in Actions and can be rerun safely. Run the command above with Node.js 24 to test the synchronization logic.

## Platform references

- [GitHub workflow events and schedules](https://docs.github.com/en/actions/reference/workflows-and-actions/events-that-trigger-workflows)
- [GitLab fine-grained access tokens](https://docs.gitlab.com/auth/tokens/fine_grained_access_tokens/)
- [GitLab Git token permissions](https://docs.gitlab.com/auth/tokens/fine_grained_access_tokens_other/)
- [GitLab REST token permissions](https://docs.gitlab.com/auth/tokens/fine_grained_access_tokens_rest/)
- [GitLab Generic Package Registry](https://docs.gitlab.com/user/packages/generic_packages/)
