# 开发 WaterWidget 免安装插件

本指南介绍第三方脚本插件。新扩展使用 Runtime V2，在「我的 → 管理」选择「本地导入」或「GitHub 导入」，核对发布者、版本和权限后确认。旧 APK 和 V1 协议见文末。

维护星域 v66 的五个官方插件请使用[官方插件构建与维护](OFFICIAL_PLUGINS.md)。官方包携带经过签名的原生后端，普通脚本包使用独立的沙箱。两类包同用 `.wplug` 扩展名，打包工具和信任范围不同。

## 从 V2 示例开始

复制[扫码笔记示例](../../plugins/scan-journal/v2/)，将 `manifest.json` 的 `id` 改成自己的反向域名标识，再修改名称、版本和页面入口。清单中的 `schemaVersion` 和 `hostApi` 都填 `2`。

| 文件 | 负责什么 |
| --- | --- |
| `manifest.json` | 插件身份、页面、申请的能力、允许访问的 HTTPS 服务和操作 |
| `ui/index.html` | 插件界面，可和自己的 CSS、JS、图片一起打包。页面通过 `WaterWidget.run(action, payload)` 调 Worker |
| `runtime/worker.js` | 用 `async function onEvent(event)` 处理页面操作，按需调用 `await ww.invoke(...)`。导入时会调用 `probe`，该操作应能离线返回 |

打包工具会补入 `ui/sdk.js`，HTML 可以直接加载 `./sdk.js`。使用 TypeScript 或第三方依赖时，先将 Worker 编译成一份独立的 `worker.js`。[接口类型](../plugin-api/v2/index.d.ts)

以下命令从仓库根目录执行，适用于在测试宿主首次导入扫码笔记 1.0.0。已有插件更新时，先将 `$publisherKey` 指向原私钥，再执行打包和校验。

```powershell
python -m pip install cryptography
New-Item -ItemType Directory -Force -Path 'host/signing' | Out-Null
$publisherKey = 'host/signing/scan-journal.pem'
$bundle = 'archive/plugin-deliveries/scan-journal/1.0.0/scan-journal-v2.wplug'
# 新插件首次签名时生成，更新已有插件请将路径指向原密钥。
if (!(Test-Path -LiteralPath $publisherKey)) {
    python host/tools/wplug.py keygen $publisherKey
    if ($LASTEXITCODE -ne 0) { throw '生成签名密钥失败' }
}
python host/tools/wplug_v2.py plugins/scan-journal/v2 $publisherKey $bundle
if ($LASTEXITCODE -ne 0) { throw '插件打包失败' }
$hash = (Get-FileHash -LiteralPath $bundle -Algorithm SHA256).Hash.ToLowerInvariant()
"$hash  $(Split-Path -Leaf $bundle)" |
    Set-Content -LiteralPath (Join-Path (Split-Path -Parent $bundle) 'SHA256SUMS.txt') -Encoding utf8NoBOM
```

## 发布和更新

已有插件更新时继续使用原插件 ID 和发布者密钥，并提高 SemVer 版本。私钥留在 `host/signing/` 或受控签名环境，归档中保存签名后的包、版本说明和 SHA-256。发布时将签名后的包作为 GitHub Release 资产上传。多资产发行版会让用户选择，应用读取发行资产。仓库链接走最新正式发行版。固定 tag 或资产链接可以复现指定版本。

```text
https://github.com/OWNER/REPO
https://github.com/OWNER/REPO/releases/tag/v1.0.0
https://github.com/OWNER/REPO/releases/download/v1.0.0/scan-journal-v2.wplug
```

更新后可在插件管理里回滚。只用已有通用能力的改动可以直接发新 `.wplug`，例如改页面、调整列表字段或更换已声明的接口。如果插件要使用旧宿主没有的通用能力，先发布支持该能力的宿主，并在发行说明标明最低测试版本。

## 通用能力示例

| 想实现的功能 | 参考实现 |
| --- | --- |
| 相机扫码、公开 HTTPS 请求 | [扫码笔记](../../plugins/scan-journal/v2/)，一期 v42 |
| 短信登录、设备与充值 | [蔚来校园](../../plugins/weilai-campus/v2/)，设备控制及充值需要二期 v43 |
| 取水与蓝牙门锁 | [慧生活](../../plugins/huilife/v2/)和[宿舍门禁](../../plugins/dorm-door/v2/)，需要三期 v44；本机设备权限需要宿主信任的发布者 |
| 每日积分计划和桌面状态 | [慧生活](../../plugins/huilife/v2/)，需要四期 v45 |
| 展示登录二维码、核验会话、浏览公开活动 | [到梦空间](../../plugins/daomeng-space/v2/)，v46 历史示例，v66 不再接受此旧 ID |

使用 `network.request` 时传清单中声明的操作名。宿主按授权执行 HTTPS 请求，登录令牌由宿主加密保管，`vault.status` 和 `vault.clear` 查询和清理该插件的会话。用户需确认 POST 和敏感操作。完整声明见 [Runtime V2 架构](RUNTIME_V2_ARCHITECTURE.md)。

## V2 验收

1. 导入并启用插件，确认页面能进入、返回和重新打开。Android 应用列表只有宿主。
2. 验证签名篡改后拒绝导入，同签名的新版本能更新和回滚。撤销授权或停用插件后检查对应调用。
3. 涉及登录、相机、付款、设备和后台任务时，用本人账号及已获授权的设备完成真机验证，并记录服务端结果。[当前真机验收清单](STAR_FIELD.md#runtime-v2-进度)

## V1 兼容参考

以下官方入口包和导入步骤适用于历史宿主。v66 会把原三个官方入口包迁移到 WPlug v3，并停用旧版到梦空间的导入路径。

旧独立 APK 的接口见 [AIDL 历史协议](../plugin-api/README.md)。V1 示例在 [plugins/offline-example/v1](../../plugins/offline-example/v1/)，用 `host/tools/wplug.py pack` 打包。旧 APK 迁为 `.wplug` 后，用户从新插件详情重新登录。

### V1 清单与页面

- `schemaVersion` 当前为 `1`。填写 `id`、`name`、`version`、`pages`，可选填 `description`、`category`、`loginPage`、`domains` 和 `capabilities`。
- `pages` 每项有 `id`、`title` 和可选的 `description`。宿主从中生成星域入口。以 `detail` 声明参数化详情入口，列表行打开 `detail.<记录标识>`。设置 `loginPage` 后，登录入口在当前插件详情中。
- ZIP 的三个条目是 `plugin.json`、`entry.js`、`signature.ed25519`。工具写入 Ed25519 公钥和脚本 SHA-256，用私钥签名原始清单字节。宿主设有 2 MiB 包上限、128 KiB JS 上限和 64 KiB 请求或返回上限。

脚本提供 `function onEvent(event)`，同步返回 JSON。宿主每次创建独立的运行实例。入参有当前 `page`、用户触发的 `action`、普通表单 `fields` 和 `signedIn`。凭据字段 `account` 与 `password` 留在宿主的登录处理里。

```javascript
function onEvent(event) {
  if (event.page === "detail.books") {
    return {title: "图书交换", blocks: [{type: "text", text: "周六 · 图书馆"}]};
  }
  return {
    title: "活动",
    blocks: [{type: "list", items: [{title: "图书交换", page: "detail.books"}]}]
  };
}
```

页面支持 `text`、`status`、`list`、`button`、`input` 和 `qr`。按钮使用 `action` 或 `page`；输入框使用 `id`、`label` 和可选的 `password`；二维码使用 `text`。登录页的组件随星域主题渲染。

### V1 联网、登录与更新

- 声明 `{"id":"net.https","required":true}` 和精确的 HTTPS 域名。返回 `{http:{url}}` 请求 JSON，可附加短表单。宿主校验域名和授权，下一次调用通过 `event.http` 返回 `status` 和 `body`。单次交互最多三次宿主请求。JavaScript 不持有宿主网络连接、文件、账号令牌或 Android 权限。
- 声明 `storage.local` 后，可以返回 `{storage:{operation:"get",key:"item"}}` 读写本插件数据。结果从 `event.storage.value` 读取。用户操作可发起 `set` 或 `remove`，写入上限为单项 4 KiB、总计 16 KiB。凭据请走宿主会话接口。
- 标准表单登录声明 `auth.session`、`loginPage` 和 `auth`。其中 `domain` 与 `path` 指向 HTTPS 登录服务，`accountField`、`passwordField` 指定表单名，`tokenPath` 指定响应 JSON 中的令牌位置。可选 `uidPath` 与 `uidHeader` 用于用户 ID，`sessionHeader` 和 `sessionPrefix` 定义会话请求头。用户点 `host.login` 后由宿主提交表单并加密保存会话。脚本的 `http` 请求加 `authenticated:true` 可让宿主为认证域名附带会话。用 `host.logout` 清除会话。
- 到梦空间示例用宿主管理的服务方二维码流程和公开活动页。慧生活、宿舍门禁与蔚来校园的 `builtin.*` 标识与原生能力由宿主固定的官方 Ed25519 指纹认定。维护者以 `WPLUG_OFFICIAL_FINGERPRINT` 提供发布公钥指纹，再分别发布签名包。
- 更新会核对发布密钥、版本和申请能力。新版本经用户确认后替换原版本，可在插件管理里回滚。停用会阻止新的插件调用，移除会清理插件文件和会话。当前版本从 GitHub 与本地文件导入。

### V1 验收

1. 导入离线示例并启用，进列表和详情，返回后关掉网络重新打开。Android 应用列表只有 WaterWidget。
2. 修改签名包中的脚本或清单再导入，应被拒绝。签名相同的更高版本应可更新和回滚。
3. 在到梦空间详情验证官方 App 扫码、重启后验证本人账号、退出登录及访问公开活动详情。登录需要用户的账号和可用的官方服务。
4. 覆盖测试版后导入慧生活和门禁，检查已有账号、绑定与待查订单，分别验收取水、停水、充值确认、积分风险提示与开门回执。停用后检查系统磁贴、小部件和 NFC 入口。
5. 蔚来校园 1.4.6 需要支持 `builtin.weilai` 的宿主（星域测试版版本码 41 起）。导入后从详情进入短信登录，旧独立 APK 的会话需要重新登录。验收扫码与手动输入、楼栋楼层和设备详情、选择充值金额及取消后返回。实际扣款由用户确认，订单结果以服务端为准。
