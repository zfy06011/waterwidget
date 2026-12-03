const origin = "https://www.5idream.net";

function onEvent(event) {
  if (event.page === "login") {
    return {
      title: "到梦空间账号",
      blocks: event.signedIn
        ? [
          {type: "status", text: "已登录"},
          {type: "button", text: "核验账号", action: "daomeng.profile"},
          {type: "button", text: "退出登录", action: "host.logout"}
        ]
        : [
          {type: "text", text: "使用到梦空间官方 App 扫描登录二维码。"},
          {type: "button", text: "获取登录二维码", action: "daomeng.begin"}
        ]
    };
  }
  const detail = /^detail\.([A-Za-z0-9_-]{1,64})$/.exec(event.page);
  if (!event.http) {
    if (detail) return {http: {url: origin + "/public/activity/detail", form: {id: detail[1]}}};
    const index = /^page\.([1-9][0-9]?)$/.exec(event.action || "");
    return {http: {url: origin + "/public/activity/list?page=" + (index ? index[1] : "1") + "&rows=10"}};
  }
  const {status, body} = event.http;
  if (status !== 200) {
    return {title: "到梦空间", blocks: [{type: "status", text: "暂时无法读取活动，请稍后重试。"}]};
  }
  if (detail) {
    const item = body.result || body.data || {};
    return {
      title: String(item.activityName || "活动详情").slice(0, 100),
      blocks: [
        {type: "text", text: String(item.startDateStr || "")},
        {type: "text", text: String(item.activityAbstract || "").slice(0, 1500)}
      ]
    };
  }
  const rows = Array.isArray(body.rows) ? body.rows : [];
  const items = rows.filter(row => /^[A-Za-z0-9_-]{1,64}$/.test(String(row.id))).map(row => ({
    title: String(row.activityName || "活动").slice(0, 100),
    description: String(row.startDateStr || "").slice(0, 100),
    page: "detail." + row.id
  }));
  const blocks = items.length ? [{type: "list", items}] : [{type: "status", text: "暂无可展示的公开活动。"}];
  const page = Number(body.page || 1);
  if (page > 1) blocks.push({type: "button", text: "上一页", action: "page." + (page - 1)});
  if (page < Number(body.total || 1) && page < 99)
    blocks.push({type: "button", text: "下一页", action: "page." + (page + 1)});
  return {title: "公开活动", blocks};
}
