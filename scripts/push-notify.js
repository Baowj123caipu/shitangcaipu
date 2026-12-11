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

const SHARECODE = 'U7NWY7QHZ7';
const WEEKDAY_CN = ['周日', '周一', '周二', '周三', '周四', '周五', '周六'];

/* 北京时间「今天」 */
function bjNow() {
  return new Date(Date.now() + TZ_OFFSET);
}

/* 取北京时间「今天」的 MM/dd */
function todayMMDD() {
  const now = bjNow();
  const mm = String(now.getUTCMonth() + 1).padStart(2, '0');
  const dd = String(now.getUTCDate()).padStart(2, '0');
  return mm + '/' + dd;
}

/* 今天星期几（北京时间） */
function weekdayName() {
  return WEEKDAY_CN[bjNow().getUTCDay()] || '';
}

/* 周末不推送（与安卓 App 的通知策略一致：仅工作日提醒） */
function isWeekend() {
  const w = bjNow().getUTCDay();
  return w === 0 || w === 6;
}

/**
 * 组装推送文案，格式与安卓 App 通知完全一致：
 *   标题：今日食堂菜单（周五）
 *   正文：菜A、菜B、菜C ｜ 汤：xx ｜ 主食：xx
 * 返回 null 表示今天没有菜单，不发通知。
 */
function buildMessage(payload) {
  const today = todayMMDD();
  const days = (payload && payload.current && payload.current.days) || [];
  const day = days.find(function(d) { return d && d.d === today; });

  const names = [];
  let soup = '';
  let staple = '';

  if (day && !day.pending) {
    if (Array.isArray(day.items) && day.items.length) {
      /* 新结构：items 保留管理端的原始顺序与角色 */
      day.items.forEach(function(it) {
        if (!it || !it.name) return;
        if (it.role === 'soup') soup = it.name;
        else if (it.role === 'staple') staple = it.name;
        else names.push(it.name);
      });
    } else {
      /* 兼容旧 payload：main / sides / soup / staple */
      if (day.main && day.main.name) names.push(day.main.name);
      (day.sides || []).forEach(function(s) { if (s && s.name) names.push(s.name); });
      if (day.soup && day.soup.name) soup = day.soup.name;
      if (day.staple) staple = typeof day.staple === 'string' ? day.staple : day.staple.name;
    }
  }

  if (!names.length) return null;

  let body = names.join('、');
  /* 汤名本身已含「汤」字时不再加前缀，避免出现「汤：汤」 */
  if (soup) body += ' ｜ ' + (soup.indexOf('汤') !== -1 ? soup : '汤：' + soup);
  if (staple) body += ' ｜ 主食：' + staple;

  return {
    title: '今日食堂菜单（' + weekdayName() + '）',
    body: body,
    url: 'index.html?sharecode=' + SHARECODE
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

  // 0) 周末不发（与 App 一致：只提醒工作日）
  if (isWeekend()) {
    console.log('今天是周末，跳过推送');
    return;
  }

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
  if (!message) {
    console.log('今天没有已发布的菜单，跳过推送');
    return;
  }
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
