/* 病患端與管理端共用：API 呼叫、DOM 建立、格式化、對話框、提示訊息。 */
'use strict';

/** 後端 API 位置（Caddy 將 /api/* 轉給 Spring Boot）。 */
const API_BASE = '/api';

const SLOT_NAMES = { MORNING: '上午診', AFTERNOON: '下午診', EVENING: '晚上診' };
const SLOT_ORDER = ['MORNING', 'AFTERNOON', 'EVENING'];
const WEEKDAY_SHORT = ['日', '一', '二', '三', '四', '五', '六'];
const WEEKDAY_ISO = { 1: '週一', 2: '週二', 3: '週三', 4: '週四', 5: '週五', 6: '週六', 7: '週日' };
const DOW_TO_ISO = { MONDAY: 1, TUESDAY: 2, WEDNESDAY: 3, THURSDAY: 4, FRIDAY: 5, SATURDAY: 6, SUNDAY: 7 };

class ApiError extends Error {
  constructor(code, message, status) {
    super(message);
    this.code = code;
    this.status = status;
  }
}

function getCookie(name) {
  const prefix = name + '=';
  for (const part of document.cookie.split(';')) {
    const c = part.trim();
    if (c.startsWith(prefix)) return decodeURIComponent(c.slice(prefix.length));
  }
  return null;
}

async function ensureCsrf() {
  if (!getCookie('XSRF-TOKEN')) {
    await fetch(API_BASE + '/admin/auth/csrf', { credentials: 'same-origin' });
  }
}

/**
 * 呼叫 API，回傳 { success, code, message, data }；失敗時丟出 ApiError（message 可直接顯示給使用者）。
 * 管理端修改資料的請求會自動帶上 CSRF token，token 失效時重新取得並重試一次。
 */
async function api(method, path, body, retried) {
  const isAdminWrite = method !== 'GET' && path.startsWith('/admin/');
  if (isAdminWrite) await ensureCsrf();
  const headers = { Accept: 'application/json' };
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  const token = getCookie('XSRF-TOKEN');
  if (method !== 'GET' && token) headers['X-XSRF-TOKEN'] = token;

  let res;
  try {
    res = await fetch(API_BASE + path, {
      method,
      headers,
      credentials: 'same-origin',
      body: body === undefined ? undefined : JSON.stringify(body),
    });
  } catch (e) {
    throw new ApiError('NETWORK', '無法連線到伺服器，請確認網路後再試一次', 0);
  }

  let json = null;
  try { json = await res.json(); } catch (e) { /* 非 JSON 回應 */ }

  if (res.ok && json && json.success !== false) return json;

  const code = (json && json.code) || 'HTTP_' + res.status;
  if (code === 'CSRF_INVALID' && !retried) {
    await fetch(API_BASE + '/admin/auth/csrf', { credentials: 'same-origin' });
    return api(method, path, body, true);
  }
  let message = (json && json.message) || defaultMessage(res.status);
  if (res.status === 429) {
    const wait = res.headers.get('Retry-After');
    message = '操作太頻繁，請' + (wait ? '約 ' + wait + ' 秒後' : '稍後') + '再試';
  }
  throw new ApiError(code, message, res.status);
}

function defaultMessage(status) {
  if (status === 401) return '請先登入';
  if (status === 403) return '沒有權限執行此操作';
  if (status === 404) return '找不到資料';
  if (status >= 500) return '系統暫時無法使用，請稍後再試';
  return '發生錯誤（' + status + '）';
}

/** 建立 DOM 元素。文字一律以 textNode 加入，避免 XSS。 */
function el(tag, attrs, ...children) {
  const node = document.createElement(tag);
  if (attrs) {
    for (const [key, value] of Object.entries(attrs)) {
      if (value === null || value === undefined || value === false) continue;
      if (key.startsWith('on') && typeof value === 'function') {
        node.addEventListener(key.slice(2), value);
      } else if (key === 'class') {
        node.className = value;
      } else if (key === 'value' || key === 'checked' || key === 'selected' || key === 'disabled') {
        node[key] = value;
      } else if (key === 'dataset') {
        Object.assign(node.dataset, value);
      } else {
        node.setAttribute(key, value === true ? '' : String(value));
      }
    }
  }
  // 日期欄位：瀏覽器預設允許輸入 6 位數年份，設定上限後年份固定為 4 位數。
  if (tag === 'input' && (node.type === 'date' || node.type === 'month')) {
    if (!node.max) node.max = node.type === 'date' ? '9999-12-31' : '9999-12';
    if (!node.min) node.min = node.type === 'date' ? '1900-01-01' : '1900-01';
    // 保險：若仍輸入超過 4 位數的年份，清空並提示。
    node.addEventListener('change', () => {
      if (node.value && node.value.split('-')[0].length !== 4) {
        node.value = '';
        toast('年份請輸入 4 位數（西元年）', 'danger');
      }
    });
  }
  appendChildren(node, children);
  return node;
}

function appendChildren(node, children) {
  for (const child of children.flat(Infinity)) {
    if (child === null || child === undefined || child === false) continue;
    node.appendChild(child instanceof Node ? child : document.createTextNode(String(child)));
  }
}

function clear(node, ...children) {
  node.replaceChildren();
  appendChildren(node, children);
  return node;
}

function $(selector, root) {
  return (root || document).querySelector(selector);
}

// ===== 日期與時間 =====
function pad(n) { return String(n).padStart(2, '0'); }

function parseDate(iso) {
  const [y, m, d] = iso.slice(0, 10).split('-').map(Number);
  return new Date(y, m - 1, d);
}

function isoDate(date) {
  return date.getFullYear() + '-' + pad(date.getMonth() + 1) + '-' + pad(date.getDate());
}

function todayIso() { return isoDate(new Date()); }

function addDays(iso, days) {
  const d = parseDate(iso);
  d.setDate(d.getDate() + days);
  return isoDate(d);
}

function fmtDate(iso) {
  if (!iso) return '';
  const d = parseDate(iso);
  return d.getFullYear() + '/' + pad(d.getMonth() + 1) + '/' + pad(d.getDate()) + '（' + WEEKDAY_SHORT[d.getDay()] + '）';
}

function fmtTime(t) { return t ? t.slice(0, 5) : ''; }

function fmtDateTime(dt) {
  if (!dt) return '';
  const [date, time] = dt.split('T');
  return fmtDate(date) + ' ' + fmtTime(time || '');
}

/** 掛號／取消截止時間的易讀說法，例如「看診當天 08:00 前」。 */
function fmtDeadline(dt, scheduleDate) {
  if (!dt) return '';
  const [date, time] = dt.split('T');
  return (date === scheduleDate ? '看診當天 ' : fmtDate(date) + ' ') + fmtTime(time) + ' 前';
}

function slotName(slot) { return SLOT_NAMES[slot] || slot; }

// ===== 提示訊息與對話框 =====
function toast(message, type) {
  let box = document.getElementById('toast');
  if (!box) {
    box = el('div', { id: 'toast', role: 'status', 'aria-live': 'polite' });
    document.body.appendChild(box);
  }
  const item = el('div', { class: 'toast ' + (type || '') }, message);
  box.appendChild(item);
  setTimeout(() => item.remove(), type === 'danger' ? 6000 : 3500);
}

function alertBox(type, ...content) {
  return el('div', { class: 'alert ' + type, role: type === 'danger' ? 'alert' : null }, ...content);
}

/**
 * 顯示對話框。buttons：[{ label, value, class }]；回傳 Promise，值為被按下按鈕的 value（關閉時為 null）。
 * 若提供 onConfirm(value)，按下非取消按鈕時先執行，丟出錯誤則顯示在對話框內、不關閉。
 */
function openDialog({ title, body, buttons, onConfirm }) {
  return new Promise((resolve) => {
    const errorArea = el('div');
    const dialog = el('dialog', { 'aria-labelledby': 'dlg-title' });
    const foot = el('div', { class: 'dialog-foot' });
    const finish = (value) => { dialog.close(); dialog.remove(); resolve(value); };
    for (const b of buttons || [{ label: '關閉', value: null, class: 'secondary' }]) {
      foot.appendChild(el('button', {
        type: 'button',
        class: 'btn ' + (b.class || ''),
        onclick: async (e) => {
          if (b.value === null || !onConfirm) return finish(b.value);
          const btn = e.currentTarget;
          btn.disabled = true;
          clear(errorArea);
          try {
            const result = await onConfirm(b.value);
            finish(result === undefined ? b.value : result);
          } catch (err) {
            clear(errorArea, alertBox('danger', err.message || String(err)));
            btn.disabled = false;
          }
        },
      }, b.label));
    }
    dialog.append(
      el('div', { class: 'dialog-body' }, el('h2', { id: 'dlg-title' }, title), body, errorArea),
      foot,
    );
    dialog.addEventListener('cancel', (e) => { e.preventDefault(); finish(null); });
    document.body.appendChild(dialog);
    dialog.showModal();
  });
}

function confirmDialog(title, message, okLabel, danger) {
  return openDialog({
    title,
    body: el('p', null, message),
    buttons: [
      { label: '返回', value: null, class: 'secondary' },
      { label: okLabel || '確定', value: true, class: danger ? 'danger' : '' },
    ],
  }).then((v) => v === true);
}

/** 執行時鎖住按鈕並顯示處理中，避免重複送出。 */
async function busy(button, task) {
  const label = button ? button.textContent : '';
  if (button) { button.disabled = true; button.textContent = '處理中…'; }
  try {
    return await task();
  } finally {
    if (button) { button.disabled = false; button.textContent = label; }
  }
}

/** 讀取表單欄位為物件（字串去除前後空白）。 */
function formValues(form) {
  const values = {};
  for (const [k, v] of new FormData(form).entries()) {
    values[k] = typeof v === 'string' ? v.trim() : v;
  }
  return values;
}

function normalizeNationalId(v) { return (v || '').trim().toUpperCase(); }
function normalizePhone(v) { return (v || '').replace(/[\s-]/g, ''); }
function isNationalIdFormat(v) { return /^[A-Z][12]\d{8}$/.test(v); }
function isMobile(v) { return /^09\d{8}$/.test(v); }
