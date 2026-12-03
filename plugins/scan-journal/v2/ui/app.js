"use strict";
const output = document.getElementById("result");
const controls = [...document.querySelectorAll("button")];
async function run(action) {
  controls.forEach(button => button.disabled = true);
  try {
    const value = await WaterWidget.run(action);
    if (value.theme) document.documentElement.dataset.theme = value.theme;
    if (value.title) document.getElementById("title").textContent = value.title;
    if (typeof value.text === "string") output.textContent = value.text || "扫码已取消";
  } catch (error) {
    output.textContent = error.message;
  } finally {
    controls.forEach(button => button.disabled = false);
  }
}
for (const control of controls) control.onclick = () => run(control.id);
run("initialize");
