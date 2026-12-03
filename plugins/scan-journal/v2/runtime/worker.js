async function onEvent({action, theme}) {
  if (action === "probe") return {ready: true};
  if (action === "initialize") return {title: "扫码笔记", theme};
  if (action === "scan") {
    const scan = await ww.invoke("camera.scan");
    const text = scan.text?.trim() || "";
    return {text, count: [...text].length};
  }
  if (action === "repository") {
    const result = await ww.invoke("network.request", {operation: "repository"});
    return {text: result.status === 200 ? result.body?.description || "WaterWidget" : "暂时无法读取公开仓库信息"};
  }
  throw Error("未知操作");
}
