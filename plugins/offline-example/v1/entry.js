function onEvent(event) {
  const activities = [
    {title: "图书交换", description: "周六 · 图书馆", page: "detail.books"},
    {title: "校园摄影", description: "周日 · 学生活动中心", page: "detail.photos"}
  ];
  if (event.page.startsWith("detail.")) {
    const item = activities.find(item => item.page === event.page);
    return {
      title: item ? item.title : "活动详情",
      blocks: [{type: "text", text: item ? item.description : "活动不存在"}]
    };
  }
  return {title: "活动列表", blocks: [{type: "list", items: activities}]};
}
