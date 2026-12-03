const assert = require("node:assert/strict");
const {readFileSync} = require("node:fs");
const {join} = require("node:path");
const {test} = require("node:test");
const {createContext, runInContext} = require("node:vm");

const source = readFileSync(process.env.DAOMENG_WORKER ||
  join(__dirname, "../../../plugins/daomeng-space/v2/runtime/worker.js"), "utf8");
const challenge = "0123456789abcdef0123456789abcdef";

function fixture() {
  const calls = [];
  const replies = {
    challenge: {status: 200, body: {result: {securityId: challenge, url: "http://www.5idream.net/login"}}},
    poll: {status: 200, signedIn: false},
    profile: {status: 200, verified: true, signedIn: true, fields: {school: "示例校园"}},
    events: {status: 200, body: {total: 3, rows: [{id: "event_1", activityName: "测试活动"}, {id: "!invalid"}]}},
    detail: {status: 200, body: {result: {activityName: "测试活动详情", activityAbstract: "概要"}}},
  };
  const context = createContext({ww: {async invoke(method, args) {
    const call = JSON.parse(JSON.stringify({method, ...args}));
    calls.push(call);
    if (method === "network.request") return replies[call.operation];
    if (method === "vault.status") return {signedIn: true};
    if (method === "vault.clear") return {signedIn: false};
    if (method === "code.qr") return {size: 21, cells: "1".repeat(441)};
    throw Error("Unexpected capability");
  }}});
  runInContext(source, context);
  return {calls, replies, async run(action, payload = {}) {
    return JSON.parse(JSON.stringify(await context.onEvent({action, payload})));
  }};
}

test("creates an approved provider QR and rejects unrelated origins", async () => {
  const h = fixture();
  const flow = await h.run("startLogin");
  assert.equal(flow.challenge, challenge);
  assert.equal(flow.qr.size, 21);
  assert.deepEqual(JSON.parse(h.calls[1].text), {
    qrCode: "https://www.5idream.net/login?securityId=" + challenge, qrType: "4"
  });
  h.replies.challenge.body.result.url = "https://www.5idream.net.unrelated.invalid/login";
  assert.match((await h.run("startLogin")).message, /地址不可用/);
  assert.equal(h.calls.filter(x => x.method === "code.qr").length, 1);
});

test("pending scans never count as signed in, and expired challenges make no request", async () => {
  const h = fixture();
  assert.equal((await h.run("pollLogin", {challenge, expiresAt: Date.now() - 1})).expired, true);
  assert.equal(h.calls.length, 0);
  const active = {challenge, expiresAt: Date.now() + 10000};
  assert.equal((await h.run("pollLogin", active)).signedIn, undefined);
  h.replies.poll.signedIn = true;
  assert.equal((await h.run("pollLogin", active)).signedIn, true);
  assert.deepEqual(h.calls[0].query, {securityId: challenge});
});

test("account verification exposes the projected school and handles revocation", async () => {
  const h = fixture();
  assert.match((await h.run("verifyAccount")).message, /示例校园/);
  h.replies.profile = {status: 401, verified: false, signedIn: false};
  assert.equal((await h.run("verifyAccount")).signedIn, false);
  assert.equal((await h.run("logout")).signedIn, false);
});

test("public activities use bounded paging and a validated detail identifier", async () => {
  const h = fixture();
  assert.equal((await h.run("activities", {page: 2})).activities.length, 1);
  assert.deepEqual(h.calls[0].query, {page: 2, rows: 10});
  assert.match((await h.run("detail", {id: "../bad"})).message, /编号无效/);
  assert.equal(h.calls.length, 1);
  assert.equal((await h.run("detail", {id: "event_1"})).detail.title, "测试活动详情");
  assert.deepEqual(h.calls[1].body, {id: "event_1"});
});
