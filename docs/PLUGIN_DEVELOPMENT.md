# 开发 WaterWidget 免安装插件

插件由签名的 `.wplug` 包交付。用户在星域选择「添加插件」，粘贴公开 GitHub 仓库、发行版或 `.wplug` 资产链接，也可以选择本地文件。确认作者和能力后，应用将插件保存到自己的目录。旧 APK 插件需要按本协议重新发布，用户在新插件详情重新登录。

## 从示例开始

`plugins/wplug/example` 包含一份可离线运行的活动列表和详情。复制该目录，修改 `plugin.json` 中的反向域名 `id`、`name`、`version` 和 `pages`。把 JS 写在 `entry.js` 里。使用 TypeScript 时先在开发机上打包成一份独立 JavaScript，再交给签名工具。

```powershell
python -m pip install cryptography
python tools/wplug.py keygen <私有目录>/publisher.pem
python tools/wplug.py pack plugins/wplug/example <私有目录>/publisher.pem example-1.0.0.wplug
```

密钥文件只保存在受控目录。后续版本继续使用相同的插件 ID 和密钥，并提高 SemVer 版本。发布时将签名后的包作为 GitHub Release 资产上传。多资产发行版会让用户选择，应用读取发行资产。仓库链接走最新正式发行版。固定 tag 或资产链接可以复现指定版本。

```text
https://github.com/OWNER/REPO
https://github.com/OWNER/REPO/releases/tag/v1.0.0
https://github.com/OWNER/REPO/releases/download/v1.0.0/example-1.0.0.wplug
```

## 清单与页面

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

## 联网、登录与更新

- 声明 `{"id":"net.https","required":true}` 和精确的 HTTPS 域名。返回 `{http:{url}}` 请求 JSON，可附加短表单。宿主校验域名和授权，下一次调用通过 `event.http` 返回 `status` 和 `body`。单次交互最多三次宿主请求。JavaScript 不持有宿主网络连接、文件、账号令牌或 Android 权限。
- 声明 `storage.local` 后，可以返回 `{storage:{operation:"get",key:"item"}}` 读写本插件数据。结果从 `event.storage.value` 读取。用户操作可发起 `set` 或 `remove`，写入上限为单项 4 KiB、总计 16 KiB。凭据请走宿主会话接口。
- 标准表单登录声明 `auth.session`、`loginPage` 和 `auth`。其中 `domain` 与 `path` 指向 HTTPS 登录服务，`accountField`、`passwordField` 指定表单名，`tokenPath` 指定响应 JSON 中的令牌位置。可选 `uidPath` 与 `uidHeader` 用于用户 ID，`sessionHeader` 和 `sessionPrefix` 定义会话请求头。用户点 `host.login` 后由宿主提交表单并加密保存会话。脚本的 `http` 请求加 `authenticated:true` 可让宿主为认证域名附带会话。用 `host.logout` 清除会话。
- 到梦空间示例用宿主管理的服务方二维码流程和公开活动页。慧生活、宿舍门禁与蔚来校园的 `builtin.*` 标识与原生能力由宿主固定的官方 Ed25519 指纹认定。维护者以 `WPLUG_OFFICIAL_FINGERPRINT` 提供发布公钥指纹，再分别发布签名包。
- 更新会核对发布密钥、版本和申请能力。新版本经用户确认后替换原版本，可在插件管理里回滚。停用会阻止新的插件调用，移除会清理插件文件和会话。当前版本从 GitHub 与本地文件导入。

## 验收

1. 导入离线示例并启用，进列表和详情，返回后关掉网络重新打开。Android 应用列表只有 WaterWidget。
2. 修改签名包中的脚本或清单再导入，应被拒绝。签名相同的更高版本应可更新和回滚。
3. 在到梦空间详情验证官方 App 扫码、重启后验证本人账号、退出登录及访问公开活动详情。登录需要用户的账号和可用的官方服务。
4. 覆盖测试版后导入慧生活和门禁，检查已有账号、绑定与待查订单，分别验收取水、停水、充值确认、积分风险提示与开门回执。停用后检查系统磁贴、小部件和 NFC 入口。
5. 蔚来校园 1.4.6 需要支持 `builtin.weilai` 的宿主（星域测试版版本码 41 起）。导入后从详情进入短信登录，旧独立 APK 的会话需要重新登录。验收扫码与手动输入、楼栋楼层和设备详情、选择充值金额及取消后返回。实际扣款由用户确认，订单结果以服务端为准。
