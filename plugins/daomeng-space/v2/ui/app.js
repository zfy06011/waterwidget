"use strict";
const el = id => document.getElementById(id);
let busy = false;
let page = 0;
let selectedChallenge = null;
let countdown = 0;

function show(area) {
  el("events").hidden = area !== "events";
  el("account").hidden = area !== "account";
  el("message").textContent = "";
}

function clearChallenge() {
  clearTimeout(countdown);
  selectedChallenge = null;
  el("qr-panel").hidden = true;
  const qr = el("qr");
  qr.getContext("2d").clearRect(0, 0, qr.width, qr.height);
}

function session(value) {
  el("login-status").textContent = value ? "已登录" : "未登录";
  el("login-controls").hidden = value;
  el("session-controls").hidden = !value;
  if (value) clearChallenge();
}

async function run(action, payload, apply = () => {}) {
  if (busy) return;
  busy = true;
  const buttons = () => [...document.querySelectorAll("button")];
  buttons().forEach(button => button.disabled = true);
  el("message").textContent = "正在处理…";
  try {
    const result = await WaterWidget.run(action, payload);
    if (typeof result.signedIn === "boolean") session(result.signedIn);
    if (result.expired) clearChallenge();
    apply(result);
    el("message").textContent = result.message || "";
  } catch (error) {
    el("message").textContent = error.message;
  } finally {
    busy = false;
    buttons().forEach(button => button.disabled = false);
  }
}

function renderQr(value) {
  if (!value.qr) return;
  const {size, cells} = value.qr;
  if (!Number.isInteger(size) || size < 21 || size > 200 || !/^[01]+$/.test(cells) || cells.length !== size * size) {
    throw Error("二维码数据无效");
  }
  selectedChallenge = {challenge: value.challenge, expiresAt: value.expiresAt};
  const canvas = el("qr");
  const scale = Math.max(1, Math.floor(240 / size));
  canvas.width = canvas.height = size * scale;
  const context = canvas.getContext("2d");
  context.fillStyle = "#fff";
  context.fillRect(0, 0, canvas.width, canvas.height);
  context.fillStyle = "#000";
  for (let index = 0; index < cells.length; index++) {
    if (cells[index] === "1") context.fillRect((index % size) * scale, Math.floor(index / size) * scale, scale, scale);
  }
  el("qr-panel").hidden = false;
  countdown = setTimeout(() => {
    clearChallenge();
    el("message").textContent = "二维码已过期，请重新获取。";
  }, Math.max(0, selectedChallenge.expiresAt - Date.now()));
}

function renderActivities(result) {
  if (!Array.isArray(result.activities)) return;
  page = result.page;
  el("previous").hidden = page <= 1;
  el("next").hidden = !result.hasMore;
  el("page-number").textContent = `第 ${page} 页`;
  el("event-list").replaceChildren(...result.activities.map(activity => {
    const button = document.createElement("button");
    button.className = "activity";
    const name = document.createElement("strong");
    const date = document.createElement("span");
    name.textContent = activity.title;
    date.textContent = activity.date;
    button.append(name, date);
    button.onclick = () => run("detail", {id: activity.id}, renderDetail);
    return button;
  }));
}

function renderDetail(result) {
  if (!result.detail) return;
  el("detail-title").textContent = result.detail.title;
  el("detail-date").textContent = result.detail.date;
  el("detail-summary").textContent = result.detail.summary;
  el("event-list").hidden = el("pages").hidden = true;
  el("detail").hidden = false;
}

el("showEvents").onclick = () => {
  show("events");
  if (!page) run("activities", {page: 1}, renderActivities);
};
el("showAccount").onclick = () => show("account");
el("challenge").onclick = () => { clearChallenge(); run("startLogin", {}, renderQr); };
el("poll").onclick = () => { if (selectedChallenge) run("pollLogin", selectedChallenge); };
el("verify").onclick = () => run("verifyAccount", {});
el("logout").onclick = () => { clearChallenge(); run("logout", {}); };
el("previous").onclick = () => run("activities", {page: page - 1}, renderActivities);
el("next").onclick = () => run("activities", {page: page + 1}, renderActivities);
el("backToList").onclick = () => {
  el("detail").hidden = true;
  el("event-list").hidden = el("pages").hidden = false;
};
async function initialize() {
  let first = "events";
  await run("initialize", {}, result => {
    document.documentElement.dataset.theme = result.theme === "dark" ? "dark" : "light";
    first = result.page === "login" ? "account" : "events";
    show(first);
  });
  if (first === "events") run("activities", {page: 1}, renderActivities);
}
initialize();
