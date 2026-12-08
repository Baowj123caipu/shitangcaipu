/**
 * 食堂菜谱 PWA 推送发送脚本
 * ------------------------------------------------------------
 * 由 GitHub Actions 定时任务调用（每天固定时间推送当天菜单），
 * 也可手动触发。职责：
 *   1) 从云端读取最新已发布菜单 menu_publish / doc_key=latest
 *   2) 取出「今天」对应的菜品（按 MM/dd 匹配 payload.current.days）
 *   3) 读取 push_subs 表全部订阅凭证
 *   4) 用 VAPID 私钥批量发送 Web Push
 *   5) 清理已失效（410/404）的订阅
 *
 * 环境变量：
 *   VAPID_PUBLIC_KEY  / VAPID_PRIVATE_KEY ：VAPID 密钥对（私钥来自 GitHub Secrets）
 *   VAPID_SUBJECT     ：mailto: 形式，默认 mailto:canteen@example.com
 * 其余云端地址为公开常量（publishable key 本身可公开）。
 */
const webpush = require('web-push');

const ENDPOINT = 'https://canteen-menu-91275.app.workbuddy.host';
const PUB_KEY_HEADER = 'wbpk_Q4Zt7ZIEntzNO7RMlHL07j_FuFeARS6WB41IM6PPAWP72BrvYXhm7KE';
const TZ_OFFSET = 8 * 60 * 60 * 1000; // 北京时间 UTC+8

function headers(json) {
  const h = { 'x-wb-webapp-access-key': PUB_KEY_HEADER, 'Accept': 'application/json' };
  if (json) h['Content-Type'] = 'application/json';
  return h;
}

async function fetchJson(url, opts) {
  const resp = await fetch(url, opts);
  if (!resp.ok) throw new Error('HTTP ' + resp.status + ' ' + url);
  const text = await resp.text();
  return text ? JSON.parse(text) : null;
}

/* 取北京时间「今天」的 MM/dd */
function todayMMDD() {
  const now = new Date(Date.now() + TZ_OFFSET);
  const mm = String(now.getUTCMonth() + 1).padStart(2, '0');
  const dd = String(now.getUTCDate()).padStart(2, '0');
  return mm + '/' + dd;
}

/* 从 payload 里找今天的菜单，组装推送文案 */
function buildMessage(payload) {
  const today = todayMMDD();
  const days = (payload && payload.current && payload.current.days) || [];
  let day = days.find(function(d) { return d && d.d === today; });
  if (!day || day.pending) {
    return {
      title: '🍚 食堂菜谱',
      body: '今天的菜单已更新，点击查看本周菜谱',
      url: 'menu_h5.html?sharecode=U7NWY7QHZ7'
    };
  }
  const parts = [];
  if (day.main && day.main.name) parts.push('主菜：' + day.main.name);
  const sides = (day.sides || []).map(function(s) { return s.name; }).filter(Boolean);
  if (sides.length) parts.push('辅菜：' + sides.join('、'));
  if (day.soup && day.soup.name) parts.push('汤：' + day.soup.name);
  if (day.staple) parts.push('主食：' + (typeof day.staple === 'string' ? day.staple : day.staple.name));
  return {
    title: '🍚 今日午餐菜单',
    body: parts.join('；') || '点击查看今日菜单',
    url: 'menu_h5.html?sharecode=U7NWY7QHZ7'
  };
}

(async function main() {
  const publicKey = process.env.VAPID_PUBLIC_KEY;
  const privateKey = process.env.VAPID_PRIVATE_KEY;
  if (!publicKey || !privateKey) {
    console.error('缺少 VAPID 密钥环境变量');
    process.exit(1);
  }
  webpush.setVapidDetails(
    process.env.VAPID_SUBJECT || 'mailto:canteen@example.com',
    publicKey,
    privateKey
  );

  // 1) 读菜单
  const pubRows = await fetchJson(
    ENDPOINT + '/.cloud/database/rest/menu_publish?doc_key=eq.latest&select=payload',
    { headers: headers(false) }
  );
  if (!pubRows || !pubRows.length || !pubRows[0].payload) {
    console.log('暂无已发布菜单，跳过推送');
    return;
  }
  const message = buildMessage(pubRows[0].payload);
  const payloadStr = JSON.stringify(message);
  console.log('推送内容:', message.title, '|', message.body);

  // 2) 读订阅
  const subs = await fetchJson(
    ENDPOINT + '/.cloud/database/rest/push_subs?select=id,endpoint,p256dh,auth',
    { headers: headers(false) }
  );
  if (!subs || !subs.length) {
    console.log('暂无订阅者，跳过推送');
    return;
  }
  console.log('订阅者数量:', subs.length);

  // 3) 批量推送
  const deadIds = [];
  let ok = 0, fail = 0;
  for (const s of subs) {
    const sub = { endpoint: s.endpoint, keys: { p256dh: s.p256dh, auth: s.auth } };
    try {
      await webpush.sendNotification(sub, payloadStr, { TTL: 3600 });
      ok++;
    } catch (e) {
      const status = e && e.statusCode;
      if (status === 410 || status === 404) {
        deadIds.push(s.id);
      }
      fail++;
      console.error('推送失败:', s.endpoint.slice(0, 40), 'status=', status, e && e.message);
    }
  }
  console.log('推送完成: 成功', ok, '失败', fail);

  // 4) 清理失效订阅
  if (deadIds.length) {
    for (const id of deadIds) {
      try {
        await fetch(ENDPOINT + '/.cloud/database/rest/push_subs?id=eq.' + id, {
          method: 'DELETE', headers: headers(false)
        });
      } catch (e) { /* 清理失败可忽略，下次再试 */ }
    }
    console.log('已清理失效订阅:', deadIds.length);
  }
})().catch(function(e) {
  console.error('推送脚本异常:', e && e.message);
  process.exit(1);
});
