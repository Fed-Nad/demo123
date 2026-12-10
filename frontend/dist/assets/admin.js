/* 管理後台：登入、首次設定、診次／掛號／醫師／週班表／休診日／設定／帳號／操作紀錄。 */
'use strict';

const admin = {
  me: null,
  doctors: null, // 快取醫師清單（下拉選單用）
};

const VIEWS = {
  schedules: viewSchedules,
  appointments: viewAppointments,
  doctors: viewDoctors,
  weekly: viewWeekly,
  holidays: viewHolidays,
  settings: () => viewSettings(false),
  users: viewUsers,
  logs: viewLogs,
};

const STATUS_NAMES = { BOOKED: '已掛號', CANCELLED: '已取消' };
const HOLIDAY_TYPES = { NATIONAL: '國定假日（休診）', CLINIC_CLOSED: '診所休診', OTHER: '其他（照常看診）' };

const app = () => $('#app');

// ===== 啟動、登入 =====
document.addEventListener('DOMContentLoaded', async () => {
  for (const tab of document.querySelectorAll('#admin-tabs .tab')) {
    tab.addEventListener('click', () => { location.hash = tab.dataset.view; });
  }
  $('#logout-btn').addEventListener('click', logout);
  window.addEventListener('hashchange', () => { if (admin.me) route(); });
  try {
    admin.me = (await api('GET', '/admin/auth/me')).data;
    afterLogin();
  } catch (e) {
    if (e.status === 401) renderLogin();
    else clear(app(), alertBox('danger', '無法連線到系統：' + e.message));
  }
});

function setChrome(loggedIn) {
  $('#admin-tabs').classList.toggle('hidden', !loggedIn);
  $('#user-box').classList.toggle('hidden', !admin.me);
  $('#user-name').textContent = admin.me ? admin.me.username + '　' : '';
  if (admin.me) {
    $('#clinic-name').textContent = admin.me.clinicName;
    document.title = admin.me.clinicName + '｜管理後台';
  }
}

function renderLogin(notice) {
  admin.me = null;
  setChrome(false);
  const message = el('div');
  const form = el('form', null,
    el('label', { class: 'field' }, el('span', null, '帳號'),
      el('input', { type: 'text', name: 'username', autocomplete: 'username', required: true, maxlength: 50 })),
    el('label', { class: 'field' }, el('span', null, '密碼'),
      el('input', { type: 'password', name: 'password', autocomplete: 'current-password', required: true, maxlength: 72 })),
    message,
    el('button', { type: 'submit', class: 'btn block' }, '登入'));
  form.addEventListener('submit', async (e) => {
    e.preventDefault();
    const v = formValues(form);
    await busy(form.querySelector('button'), async () => {
      try {
        await fetch(API_BASE + '/admin/auth/csrf', { credentials: 'same-origin' });
        admin.me = (await api('POST', '/admin/auth/login', { username: v.username, password: form.password.value })).data;
        afterLogin();
      } catch (err) {
        clear(message, alertBox('danger', err.message));
        form.password.value = '';
        form.password.focus();
      }
    });
  });
  clear(app(), el('div', { class: 'center-box' },
    notice ? alertBox('info', notice) : null,
    el('div', { class: 'card' }, el('h2', null, '管理者登入'), form)));
  form.username.focus();
}

async function logout() {
  try { await api('POST', '/admin/auth/logout'); } catch (e) { /* 已登出也沒關係 */ }
  renderLogin('已登出。');
}

function afterLogin() {
  setChrome(false);
  if (admin.me.mustChangePassword) return renderForcedPassword();
  if (!admin.me.setupCompleted) return viewSettings(true);
  setChrome(true);
  route();
}

/** API 錯誤的統一處理：登入逾時回到登入頁、須改密碼時切到改密碼頁。 */
function handleError(e, target) {
  if (e.status === 401) { renderLogin('登入已逾時，請重新登入。'); return; }
  if (e.code === 'PASSWORD_CHANGE_REQUIRED') { renderForcedPassword(); return; }
  if (target) clear(target, alertBox('danger', e.message));
  else toast(e.message, 'danger');
}

function route() {
  const name = (location.hash || '#schedules').slice(1);
  const view = VIEWS[name] ? name : 'schedules';
  for (const tab of document.querySelectorAll('#admin-tabs .tab')) {
    tab.classList.toggle('active', tab.dataset.view === view);
  }
  VIEWS[view]();
}

async function doctorList(force) {
  if (!admin.doctors || force) admin.doctors = (await api('GET', '/admin/doctors')).data;
  return admin.doctors;
}

function doctorOptions(doctors, selected, includeAll) {
  return [
    includeAll ? el('option', { value: '' }, '全部醫師') : null,
    doctors.map((d) => el('option', { value: d.id, selected: String(d.id) === String(selected) },
      d.name + (d.active ? '' : '（停用）'))),
  ];
}

function slotOptions(selected) {
  return SLOT_ORDER.map((s) => el('option', { value: s, selected: s === selected }, slotName(s)));
}

function page(title, actions, ...content) {
  return clear(app(),
    el('div', { class: 'card-head' }, el('h2', null, title), actions ? el('div', { class: 'actions', style: null }, actions) : null),
    ...content);
}

// ===== 共用：排班變更預覽、停診通知名單 =====
function planView(plan) {
  if (!plan) return null;
  const sections = [
    ['created', '新增診次'],
    ['reopened', '重新開放'],
    ['capacityChanged', '調整名額'],
    ['removed', '移除／關閉（無人掛號）'],
  ];
  const parts = [];
  const changed = sections.some(([k]) => plan[k].length > 0);
  if (!changed && plan.conflicts.length === 0) {
    parts.push(el('p', { class: 'muted' }, '診次不會有任何變動。'));
  }
  for (const [key, label] of sections) {
    const items = plan[key];
    if (items.length === 0) continue;
    parts.push(el('p', null, el('strong', null, label + '：' + items.length + ' 個')));
    parts.push(el('ul', { class: 'plan-list' }, items.slice(0, 30).map(planItem),
      items.length > 30 ? el('li', { class: 'muted' }, '…其餘 ' + (items.length - 30) + ' 個') : null));
  }
  if (plan.conflicts.length > 0) {
    parts.push(alertBox('warn',
      el('p', null, el('strong', null, '需要您處理：' + plan.conflicts.length + ' 個診次')),
      el('p', { class: 'small' }, '這些診次已有病患掛號，系統不會自動移除或縮減。請到「診次管理」決定是否停診，並電話通知病患。'),
      el('ul', { class: 'plan-list' }, plan.conflicts.map(planItem))));
  }
  return el('div', null, parts);
}

function planItem(i) {
  return el('li', null, fmtDate(i.date) + ' ' + slotName(i.timeSlot) + ' ' + (i.doctorName || ''),
    i.capacity != null ? '，名額 ' + i.capacity : '',
    i.bookedCount ? '，已掛號 ' + i.bookedCount : '',
    i.note ? el('span', { class: 'muted' }, '（' + i.note + '）') : null);
}

/** 停診後需電話通知的病患名單。 */
function closedSchedulesView(list) {
  const withPatients = (list || []).filter((c) => c.appointments.length > 0);
  if (!list || list.length === 0) return el('p', { class: 'muted' }, '沒有診次被關閉。');
  return el('div', null,
    el('p', null, '共關閉 ' + list.length + ' 個診次，其中 ' + withPatients.length + ' 個有病患需要通知。'),
    withPatients.map((c) => el('div', { class: 'stack' },
      el('h3', null, fmtDate(c.schedule.date) + ' ' + slotName(c.schedule.timeSlot) + ' ' + c.schedule.doctorName),
      patientTable(c.appointments, false),
      el('p', null, el('a', { href: exportUrl(c.schedule.id), class: 'small' }, '下載此名單（CSV）')))));
}

function exportUrl(scheduleId) {
  return API_BASE + '/admin/schedules/' + scheduleId + '/appointments/export';
}

function patientTable(rows, withCancel, onCancel) {
  if (rows.length === 0) return el('p', { class: 'muted' }, '沒有掛號。');
  return el('div', { class: 'table-wrap' }, el('table', null,
    el('thead', null, el('tr', null,
      el('th', null, '號碼'), el('th', null, '姓名'), el('th', null, '電話'), el('th', null, '狀態'),
      withCancel ? el('th', null, '') : null)),
    el('tbody', null, rows.map((a) => el('tr', { class: a.status === 'CANCELLED' ? 'dim' : null },
      el('td', null, a.queueNumber),
      el('td', null, a.patientName),
      el('td', { class: 'nowrap' }, a.patientContact ? el('a', { href: 'tel:' + a.patientContact }, a.patientContact) : '—'),
      el('td', null, STATUS_NAMES[a.status] || a.status,
        a.cancelledAt ? el('div', { class: 'small muted' },
          (a.cancelledBy === 'ADMIN' ? '診所' : '病患') + '取消 ' + fmtDateTime(a.cancelledAt)) : null),
      withCancel ? el('td', null, a.status === 'BOOKED'
        ? el('button', { type: 'button', class: 'btn small danger secondary', onclick: (e) => onCancel(a, e.currentTarget) }, '代為取消')
        : null) : null)))));
}

async function cancelForPatient(appointmentId, label) {
  const ok = await confirmDialog('代病患取消掛號', '確定取消「' + label + '」的掛號？取消後名額會釋出。', '確定取消', true);
  if (!ok) return false;
  try {
    await api('POST', '/admin/appointments/' + encodeURIComponent(appointmentId) + '/cancel');
    toast('已取消掛號', 'ok');
    return true;
  } catch (e) {
    handleError(e);
    return false;
  }
}

// ===== 診次管理 =====
const scheduleFilter = { from: null, to: null, doctorId: '', status: '' };

async function viewSchedules() {
  if (!scheduleFilter.from) {
    scheduleFilter.from = todayIso();
    scheduleFilter.to = addDays(todayIso(), 13);
  }
  const result = el('div');
  let doctors = [];
  try { doctors = await doctorList(); } catch (e) { return handleError(e, app()); }

  const form = el('form', { class: 'card' },
    el('div', { class: 'row' },
      el('label', { class: 'field' }, el('span', null, '從'), el('input', { type: 'date', name: 'from', value: scheduleFilter.from })),
      el('label', { class: 'field' }, el('span', null, '到'), el('input', { type: 'date', name: 'to', value: scheduleFilter.to })),
      el('label', { class: 'field' }, el('span', null, '醫師'), el('select', { name: 'doctorId' }, doctorOptions(doctors, scheduleFilter.doctorId, true))),
      el('label', { class: 'field' }, el('span', null, '狀態'), el('select', { name: 'status' },
        el('option', { value: '' }, '全部'),
        el('option', { value: 'OPEN', selected: scheduleFilter.status === 'OPEN' }, '開放'),
        el('option', { value: 'CLOSED', selected: scheduleFilter.status === 'CLOSED' }, '停診'))),
      el('div', { class: 'field' }, el('button', { type: 'submit', class: 'btn' }, '查詢'))));
  form.addEventListener('submit', (e) => {
    e.preventDefault();
    Object.assign(scheduleFilter, formValues(form));
    loadSchedules(result);
  });

  page('診次管理', [
    el('button', { type: 'button', class: 'btn secondary', onclick: runGeneration }, '立即排班'),
    el('button', { type: 'button', class: 'btn', onclick: () => createScheduleDialog(doctors, result) }, '＋ 新增加診'),
  ], form, result);
  loadSchedules(result);
}

async function loadSchedules(target) {
  clear(target, el('p', { class: 'muted' }, '載入中…'));
  const q = new URLSearchParams();
  for (const [k, v] of Object.entries(scheduleFilter)) if (v) q.set(k, v);
  try {
    const list = (await api('GET', '/admin/schedules?' + q)).data;
    if (list.length === 0) {
      clear(target, el('div', { class: 'card' }, el('p', { class: 'empty' },
        '這段期間沒有診次。若尚未設定醫師週班表，請先到「週班表」新增。')));
      return;
    }
    clear(target, el('div', { class: 'card' }, el('div', { class: 'table-wrap' }, el('table', null,
      el('thead', null, el('tr', null,
        el('th', null, '日期'), el('th', null, '時段'), el('th', null, '醫師'), el('th', null, '掛號／名額'),
        el('th', null, '狀態'), el('th', null, ''))),
      el('tbody', null, list.map((s) => scheduleRow(s, target)))))));
  } catch (e) {
    handleError(e, target);
  }
}

function scheduleRow(s, target) {
  const closed = s.status === 'CLOSED';
  const reload = () => loadSchedules(target);
  return el('tr', { class: closed ? 'dim' : null },
    el('td', { class: 'nowrap' }, fmtDate(s.date)),
    el('td', { class: 'nowrap' }, slotName(s.timeSlot)),
    el('td', null, s.doctorName),
    el('td', { class: 'nowrap' }, s.bookedCount + ' / ' + s.capacity,
      s.remainingCount === 0 && !closed ? el('span', { class: 'badge warn' }, ' 額滿') : null),
    el('td', null,
      closed ? el('span', { class: 'badge danger' }, '停診') : el('span', { class: 'badge ok' }, '開放'),
      s.source === 'MANUAL' ? el('span', { class: 'badge' }, ' 手動') : null,
      closed && s.closureReason ? el('div', { class: 'small muted' }, s.closureReason) : null),
    el('td', null, el('div', { class: 'actions' },
      el('button', { type: 'button', class: 'btn small secondary', onclick: () => showScheduleAppointments(s, reload) }, '名單'),
      closed
        ? el('button', { type: 'button', class: 'btn small secondary', onclick: () => reopenSchedule(s, reload) }, '恢復開診')
        : [
          el('button', { type: 'button', class: 'btn small secondary', onclick: () => changeCapacity(s, reload) }, '改名額'),
          el('button', { type: 'button', class: 'btn small danger secondary', onclick: () => closeSchedule(s, reload) }, '停診'),
        ])));
}

function scheduleLabel(s) {
  return fmtDate(s.date) + ' ' + slotName(s.timeSlot) + ' ' + s.doctorName;
}

async function showScheduleAppointments(s, reload) {
  const body = el('div', null, el('p', { class: 'muted' }, '載入中…'));
  const load = async () => {
    try {
      const rows = (await api('GET', '/admin/schedules/' + s.id + '/appointments')).data;
      const booked = rows.filter((r) => r.status === 'BOOKED').length;
      clear(body,
        el('p', null, '有效掛號 ' + booked + ' 人（名額 ' + s.capacity + '）'),
        patientTable(rows, true, async (a, btn) => {
          if (await busy(btn, () => cancelForPatient(a.appointmentId, a.patientName))) { load(); changed = true; }
        }),
        el('p', null, el('a', { href: exportUrl(s.id) }, '下載名單（CSV，可用 Excel 開啟）')));
    } catch (e) {
      handleError(e, body);
    }
  };
  let changed = false;
  load();
  await openDialog({ title: scheduleLabel(s) + ' 掛號名單', body });
  if (changed) reload();
}

async function closeSchedule(s, reload) {
  const reason = el('input', { type: 'text', maxlength: 255, placeholder: '例如：醫師請假、颱風停診' });
  const result = await openDialog({
    title: '停診：' + scheduleLabel(s),
    body: el('div', null,
      el('p', null, '目前有 ', el('strong', null, s.bookedCount + ' 位'), '病患掛號。停診後病患無法再掛號，系統會列出需要通知的病患名單。'),
      el('label', { class: 'field' }, el('span', null, '停診原因（病患查詢時看得到）'), reason)),
    buttons: [{ label: '返回', value: null, class: 'secondary' }, { label: '確定停診', value: 'close', class: 'danger' }],
    onConfirm: async () => (await api('PATCH', '/admin/schedules/' + s.id + '/close', { reason: reason.value.trim() || null })).data,
  });
  if (!result) return;
  reload();
  await openDialog({ title: '已停診，請通知下列病患', body: closedSchedulesView([result]) });
}

async function reopenSchedule(s, reload) {
  if (!await confirmDialog('恢復開診', '確定恢復「' + scheduleLabel(s) + '」？恢復後病患可再掛號（先前被取消的掛號不會自動恢復）。', '恢復開診')) return;
  try {
    await api('PATCH', '/admin/schedules/' + s.id + '/reopen');
    toast('已恢復開診', 'ok');
    reload();
  } catch (e) { handleError(e); }
}

async function changeCapacity(s, reload) {
  const input = el('input', { type: 'number', min: Math.max(1, s.bookedCount), value: s.capacity });
  const ok = await openDialog({
    title: '修改名額：' + scheduleLabel(s),
    body: el('div', null,
      el('label', { class: 'field' }, el('span', null, '名額'), input,
        el('small', { class: 'hint' }, '目前已掛號 ' + s.bookedCount + ' 人，名額不可低於此數。修改後，此診次不再依週班表自動調整名額。'))),
    buttons: [{ label: '返回', value: null, class: 'secondary' }, { label: '儲存', value: true }],
    onConfirm: () => api('PATCH', '/admin/schedules/' + s.id + '/capacity', { capacity: Number(input.value) }),
  });
  if (ok) { toast('名額已更新', 'ok'); reload(); }
}

async function createScheduleDialog(doctors, target) {
  const form = el('form', null,
    el('label', { class: 'field' }, el('span', null, '醫師'), el('select', { name: 'doctorId' }, doctorOptions(doctors.filter((d) => d.active)))),
    el('label', { class: 'field' }, el('span', null, '日期'), el('input', { type: 'date', name: 'scheduleDate', min: todayIso(), value: todayIso() })),
    el('label', { class: 'field' }, el('span', null, '時段'), el('select', { name: 'timeSlot' }, slotOptions('MORNING'))),
    el('label', { class: 'field' }, el('span', null, '名額'), el('input', { type: 'number', name: 'capacity', min: 1, placeholder: '留空使用預設名額' })),
    el('p', { class: 'muted small' }, '用於週班表以外的臨時加診；手動新增的診次不會被自動排班移除。'));
  const ok = await openDialog({
    title: '新增加診',
    body: form,
    buttons: [{ label: '返回', value: null, class: 'secondary' }, { label: '新增', value: true }],
    onConfirm: () => {
      const v = formValues(form);
      return api('POST', '/admin/schedules', {
        doctorId: Number(v.doctorId), scheduleDate: v.scheduleDate, timeSlot: v.timeSlot,
        capacity: v.capacity ? Number(v.capacity) : null,
      });
    },
  });
  if (ok) { toast('診次已建立', 'ok'); loadSchedules(target); }
}

async function runGeneration() {
  let preview;
  try {
    preview = (await api('POST', '/admin/schedules/generation?dryRun=true')).data;
  } catch (e) { return handleError(e); }
  const result = await openDialog({
    title: '立即排班',
    body: el('div', null, el('p', { class: 'muted small' },
      '系統每天凌晨會自動排班。若剛修改設定想立即看到結果，可在此執行。以下為將發生的變動：'), planView(preview)),
    buttons: [{ label: '返回', value: null, class: 'secondary' }, { label: '執行', value: true }],
    onConfirm: async () => (await api('POST', '/admin/schedules/generation')).data,
  });
  if (result) {
    toast('排班完成', 'ok');
    route();
  }
}

// ===== 掛號查詢 =====
const appointmentFilter = { from: null, to: null, patientName: '', contact: '', status: 'BOOKED', doctorId: '' };

async function viewAppointments() {
  if (!appointmentFilter.from) {
    appointmentFilter.from = todayIso();
    appointmentFilter.to = addDays(todayIso(), 30);
  }
  let doctors = [];
  try { doctors = await doctorList(); } catch (e) { return handleError(e, app()); }
  const result = el('div');
  const f = appointmentFilter;
  const form = el('form', { class: 'card' },
    el('div', { class: 'row' },
      el('label', { class: 'field' }, el('span', null, '看診日 從'), el('input', { type: 'date', name: 'from', value: f.from })),
      el('label', { class: 'field' }, el('span', null, '到'), el('input', { type: 'date', name: 'to', value: f.to })),
      el('label', { class: 'field' }, el('span', null, '醫師'), el('select', { name: 'doctorId' }, doctorOptions(doctors, f.doctorId, true)))),
    el('div', { class: 'row' },
      el('label', { class: 'field' }, el('span', null, '病患姓名'), el('input', { type: 'text', name: 'patientName', value: f.patientName, placeholder: '請輸入完整姓名' })),
      el('label', { class: 'field' }, el('span', null, '電話'), el('input', { type: 'tel', name: 'contact', value: f.contact, placeholder: '請輸入完整號碼' })),
      el('label', { class: 'field' }, el('span', null, '狀態'), el('select', { name: 'status' },
        el('option', { value: '' }, '全部'),
        el('option', { value: 'BOOKED', selected: f.status === 'BOOKED' }, '已掛號'),
        el('option', { value: 'CANCELLED', selected: f.status === 'CANCELLED' }, '已取消'))),
      el('div', { class: 'field' }, el('button', { type: 'submit', class: 'btn' }, '搜尋'))));
  form.addEventListener('submit', (e) => {
    e.preventDefault();
    Object.assign(appointmentFilter, formValues(form));
    loadAppointments(result);
  });
  page('掛號查詢', null, form, result);
  loadAppointments(result);
}

async function loadAppointments(target) {
  clear(target, el('p', { class: 'muted' }, '搜尋中…'));
  const q = new URLSearchParams();
  for (const [k, v] of Object.entries(appointmentFilter)) if (v) q.set(k, v);
  try {
    const list = (await api('GET', '/admin/appointments?' + q)).data;
    if (list.length === 0) {
      clear(target, el('div', { class: 'card' }, el('p', { class: 'empty' }, '沒有符合條件的掛號。')));
      return;
    }
    clear(target, el('div', { class: 'card' },
      el('p', { class: 'muted small' }, '共 ' + list.length + ' 筆' + (list.length >= 500 ? '（最多顯示 500 筆，請縮小範圍）' : '')),
      el('div', { class: 'table-wrap' }, el('table', null,
        el('thead', null, el('tr', null,
          el('th', null, '看診日'), el('th', null, '時段'), el('th', null, '醫師'), el('th', null, '號碼'),
          el('th', null, '病患'), el('th', null, '電話'), el('th', null, '狀態'), el('th', null, ''))),
        el('tbody', null, list.map((a) => el('tr', { class: a.status === 'CANCELLED' ? 'dim' : null },
          el('td', { class: 'nowrap' }, fmtDate(a.date)),
          el('td', { class: 'nowrap' }, slotName(a.timeSlot)),
          el('td', null, a.doctorName),
          el('td', null, a.queueNumber),
          el('td', null, a.patientName),
          el('td', { class: 'nowrap' }, a.patientContact || '—'),
          el('td', null, STATUS_NAMES[a.status] || a.status,
            a.cancelledAt ? el('div', { class: 'small muted' }, (a.cancelledBy === 'ADMIN' ? '診所' : '病患') + '取消') : null),
          el('td', null, a.status === 'BOOKED' ? el('button', {
            type: 'button', class: 'btn small danger secondary',
            onclick: async (e) => {
              if (await busy(e.currentTarget, () => cancelForPatient(a.appointmentId, a.patientName + ' ' + fmtDate(a.date) + ' ' + slotName(a.timeSlot)))) {
                loadAppointments(target);
              }
            },
          }, '代為取消') : null))))))));
  } catch (e) {
    handleError(e, target);
  }
}

// ===== 醫師 =====
async function viewDoctors() {
  const list = el('div');
  page('醫師', [el('button', { type: 'button', class: 'btn', onclick: () => editDoctor(null, list) }, '＋ 新增醫師')], list);
  loadDoctors(list);
}

async function loadDoctors(target) {
  try {
    const doctors = await doctorList(true);
    if (doctors.length === 0) {
      clear(target, el('div', { class: 'card' }, el('p', { class: 'empty' }, '尚未建立醫師。請按「新增醫師」，再到「週班表」設定看診時段。')));
      return;
    }
    clear(target, el('div', { class: 'card' }, el('div', { class: 'table-wrap' }, el('table', null,
      el('thead', null, el('tr', null, el('th', null, '排序'), el('th', null, '姓名'), el('th', null, '職稱'), el('th', null, '科別'),
        el('th', null, '專長'), el('th', null, '狀態'), el('th', null, ''))),
      el('tbody', null, doctors.map((d) => el('tr', { class: d.active ? null : 'dim' },
        el('td', null, d.sortOrder),
        el('td', null, d.name),
        el('td', null, d.title || ''),
        el('td', null, d.department || ''),
        el('td', { class: 'small' }, d.specialty || ''),
        el('td', null, d.active ? el('span', { class: 'badge ok' }, '看診中') : el('span', { class: 'badge' }, '停用')),
        el('td', null, el('div', { class: 'actions' },
          el('button', { type: 'button', class: 'btn small secondary', onclick: () => editDoctor(d, target) }, '編輯'),
          el('button', {
            type: 'button', class: 'btn small ' + (d.active ? 'danger secondary' : 'secondary'),
            onclick: () => toggleDoctor(d, target),
          }, d.active ? '停用' : '啟用'))))))))));
  } catch (e) {
    handleError(e, target);
  }
}

async function editDoctor(d, target) {
  const form = el('form', null,
    el('label', { class: 'field' }, el('span', null, '姓名 *'), el('input', { type: 'text', name: 'name', maxlength: 50, value: d ? d.name : '' })),
    el('div', { class: 'row top' },
      el('label', { class: 'field' }, el('span', null, '職稱'), el('input', { type: 'text', name: 'title', maxlength: 50, value: d ? d.title || '' : '', placeholder: '例如：院長、主治醫師' })),
      el('label', { class: 'field' }, el('span', null, '科別'), el('input', { type: 'text', name: 'department', maxlength: 100, value: d ? d.department || '' : '', placeholder: '例如：家醫科' }))),
    el('label', { class: 'field' }, el('span', null, '專長'), el('input', { type: 'text', name: 'specialty', maxlength: 255, value: d ? d.specialty || '' : '' })),
    el('label', { class: 'field' }, el('span', null, '簡介'), el('textarea', { name: 'intro', maxlength: 2000 }, d ? d.intro || '' : '')),
    el('label', { class: 'field' }, el('span', null, '排序'), el('input', { type: 'number', name: 'sortOrder', min: 0, max: 9999, value: d ? d.sortOrder : 0 }),
      el('small', { class: 'hint' }, '數字小的排在前面（掛號頁面的醫師介紹順序）。')));
  const ok = await openDialog({
    title: d ? '編輯醫師' : '新增醫師',
    body: form,
    buttons: [{ label: '返回', value: null, class: 'secondary' }, { label: '儲存', value: true }],
    onConfirm: () => {
      const v = formValues(form);
      if (!v.name) throw new Error('請填寫姓名');
      const body = { name: v.name, title: v.title || null, department: v.department || null, specialty: v.specialty || null, intro: v.intro || null, sortOrder: Number(v.sortOrder || 0) };
      return d ? api('PUT', '/admin/doctors/' + d.id, body) : api('POST', '/admin/doctors', body);
    },
  });
  if (ok) {
    toast(d ? '醫師資料已更新' : '醫師已建立' + '，請到「週班表」設定看診時段', 'ok');
    loadDoctors(target);
  }
}

async function toggleDoctor(d, target) {
  const deactivate = d.active;
  const ok = await confirmDialog(deactivate ? '停用醫師' : '啟用醫師',
    deactivate
      ? '停用「' + d.name + '」後，今天起的所有診次都會關閉，已掛號的病患需要通知。確定停用？'
      : '啟用「' + d.name + '」後，系統會依其週班表重新產生診次。',
    deactivate ? '確定停用' : '確定啟用', deactivate);
  if (!ok) return;
  try {
    const result = (await api('PATCH', '/admin/doctors/' + d.id + '/active', { active: !deactivate })).data;
    loadDoctors(target);
    if (deactivate) {
      await openDialog({ title: '已停用，請通知下列病患', body: closedSchedulesView(result.closedSchedules) });
    } else {
      await openDialog({ title: '已啟用', body: planView(result.plan) });
    }
  } catch (e) { handleError(e); }
}

// ===== 週班表 =====
let weeklyDoctorFilter = ''; // '' = 全部醫師（預設）；否則為醫師編號

async function viewWeekly() {
  const target = el('div');
  let doctors;
  try { doctors = await doctorList(true); } catch (e) { return handleError(e, app()); }
  // 已停用的醫師不顯示在週班表（選單與表格）。
  const activeDoctors = doctors.filter((d) => d.active);
  if (weeklyDoctorFilter && !activeDoctors.some((d) => String(d.id) === weeklyDoctorFilter)) weeklyDoctorFilter = '';
  const filter = el('select', {
    'aria-label': '選擇醫師',
    onchange: () => { weeklyDoctorFilter = filter.value; loadWeekly(target, doctors); },
  }, doctorOptions(activeDoctors, weeklyDoctorFilter, true));
  filter.options[0].textContent = ''; // 空白選項＝全部醫師
  page('週班表', [
    el('label', { class: 'inline-field' }, el('span', null, '醫師'), filter),
    el('button', {
      type: 'button', class: 'btn', disabled: activeDoctors.length === 0,
      onclick: () => editWeekly(null, doctors, target, { doctorId: weeklyDoctorFilter }),
    }, '＋ 新增班表'),
  ],
  el('div', { class: 'alert info compact' },
    el('p', null, '週班表決定醫師每週固定的看診時段，系統會依此自動產生未來的診次。'),
    el('p', null, '點選格子中的班表可編輯或停用；點「＋」可在該時段新增班表。')),
  activeDoctors.length === 0 ? alertBox('warn', '目前沒有看診中的醫師，請先到「醫師」新增或啟用醫師。') : null,
  target);
  $('.card-head h2', app()).classList.add('week-title');
  loadWeekly(target, doctors);
}

function fmtDateShort(iso) {
  return iso ? iso.slice(0, 10).replace(/-/g, '/') : '';
}

async function loadWeekly(target, doctors) {
  try {
    // 只顯示使用中的班表；停用的不顯示。
    const active = (await api('GET', '/admin/weekly-schedules')).data.filter((w) => w.active);
    // 「全部醫師」：每位看診中的醫師一張表，由上而下排列；選定醫師：只顯示該醫師。已停用的醫師不顯示。
    const shown = doctors.filter((d) => d.active && (!weeklyDoctorFilter || String(d.id) === weeklyDoctorFilter));
    if (shown.length === 0) { clear(target); return; }
    const days = [1, 2, 3, 4, 5, 6, 7];

    const grid = (doctor) => {
      const mine = active.filter((w) => w.doctorId === doctor.id);
      // 有使用中班表的格子不顯示「＋」；沒有班表的格子只顯示「＋」。
      const cell = (weekday, slot) => {
        const entries = mine.filter((w) => w.weekday === weekday && w.timeSlot === slot)
          .sort((a, b) => a.effectiveFrom.localeCompare(b.effectiveFrom));
        return el('td', null, el('div', { class: 'week-cell' },
          entries.length
            ? entries.map((w) => el('button', {
              type: 'button', class: 'week-entry', title: '點選以編輯或停用',
              onclick: () => weeklyActions(w, doctors, target),
            },
            el('span', { class: 'status' }, '使用中'),
            el('span', { class: 'sub' }, '名額 ' + w.capacity)))
            : el('button', {
              type: 'button', class: 'week-add',
              'aria-label': '新增' + doctor.name + WEEKDAY_ISO[weekday] + slotName(slot) + '班表',
              onclick: () => editWeekly(null, doctors, target, { doctorId: String(doctor.id), weekday, timeSlot: slot }),
            }, '＋')));
      };
      return el('div', { class: 'card' },
        el('h2', { class: 'week-doctor' }, doctor.name + (doctor.active ? '' : '（停用）')),
        el('div', { class: 'table-wrap' }, el('table', { class: 'week-grid' },
          el('thead', null, el('tr', null, el('th', { class: 'slot-col' }, '時段'), days.map((d) => el('th', null, WEEKDAY_ISO[d])))),
          el('tbody', null, SLOT_ORDER.map((slot) => el('tr', null,
            el('th', { class: 'slot-col', scope: 'row' }, slotName(slot)),
            days.map((d) => cell(d, slot))))))));
    };
    clear(target, shown.map(grid));
  } catch (e) {
    handleError(e, target);
  }
}

/** 點選格子中的班表：選擇編輯或停用／啟用。 */
async function weeklyActions(w, doctors, target) {
  const choice = await openDialog({
    title: w.doctorName + '　' + WEEKDAY_ISO[w.weekday] + ' ' + slotName(w.timeSlot),
    body: el('dl', { class: 'summary' },
      el('dt', null, '生效期間'), el('dd', null, fmtDate(w.effectiveFrom) + ' 起' + (w.effectiveTo ? '，至 ' + fmtDate(w.effectiveTo) : '')),
      el('dt', null, '名額'), el('dd', null, w.capacity),
      el('dt', null, '狀態'), el('dd', null, w.active ? '使用中' : '停用')),
    buttons: [
      { label: '返回', value: null, class: 'secondary' },
      { label: '編輯', value: 'edit', class: 'secondary' },
      { label: w.active ? '停用' : '啟用', value: 'toggle', class: w.active ? 'danger' : '' },
    ],
  });
  if (choice === 'edit') editWeekly(w, doctors, target);
  if (choice === 'toggle') toggleWeekly(w, doctors, target);
}

/** 先 dryRun 取得預覽，確認後才真正送出。 */
async function previewThenApply(title, request) {
  let preview;
  try {
    preview = (await request(true)).data;
  } catch (e) { handleError(e); return null; }
  return openDialog({
    title,
    body: el('div', null, el('p', null, '儲存後，診次將有以下變動：'), planView(preview.plan)),
    buttons: [{ label: '返回', value: null, class: 'secondary' }, { label: '確認儲存', value: true }],
    onConfirm: async () => (await request(false)).data,
  });
}

async function editWeekly(w, doctors, target, preset) {
  const p = preset || {};
  const weekday = w ? w.weekday : p.weekday;
  const form = el('form', null,
    el('label', { class: 'field' }, el('span', null, '醫師'), el('select', { name: 'doctorId' },
      doctorOptions(w ? doctors : doctors.filter((d) => d.active), w ? w.doctorId : p.doctorId))),
    el('div', { class: 'row top' },
      el('label', { class: 'field' }, el('span', null, '星期'), el('select', { name: 'weekday' },
        [1, 2, 3, 4, 5, 6, 7].map((n) => el('option', { value: n, selected: weekday === n }, WEEKDAY_ISO[n])))),
      el('label', { class: 'field' }, el('span', null, '時段'), el('select', { name: 'timeSlot' }, slotOptions(w ? w.timeSlot : p.timeSlot || 'MORNING'))),
      el('label', { class: 'field' }, el('span', null, '名額'), el('input', { type: 'number', name: 'capacity', min: 1, value: w ? w.capacity : '', placeholder: '預設名額' }))),
    el('div', { class: 'row top' },
      el('label', { class: 'field' }, el('span', null, '開始日期'), el('input', { type: 'date', name: 'effectiveFrom', value: w ? w.effectiveFrom : todayIso() })),
      el('label', { class: 'field' }, el('span', null, '結束日期（可留空）'), el('input', { type: 'date', name: 'effectiveTo', value: w ? w.effectiveTo || '' : '' }))));
  const filled = await openDialog({
    title: w ? '編輯週班表' : '新增週班表',
    body: form,
    buttons: [{ label: '返回', value: null, class: 'secondary' }, { label: '下一步：預覽變動', value: true }],
    onConfirm: () => {
      const v = formValues(form);
      if (!v.effectiveFrom) throw new Error('請填寫開始日期');
      if (v.effectiveTo && v.effectiveTo < v.effectiveFrom) throw new Error('結束日期不可早於開始日期');
      return {
        doctorId: Number(v.doctorId), weekday: Number(v.weekday), timeSlot: v.timeSlot,
        capacity: v.capacity ? Number(v.capacity) : null, effectiveFrom: v.effectiveFrom, effectiveTo: v.effectiveTo || null,
      };
    },
  });
  if (!filled) return;
  const result = await previewThenApply(w ? '確認修改週班表' : '確認新增週班表', (dryRun) => w
    ? api('PUT', '/admin/weekly-schedules/' + w.id + '?dryRun=' + dryRun, filled)
    : api('POST', '/admin/weekly-schedules?dryRun=' + dryRun, filled));
  if (result) { toast('週班表已儲存', 'ok'); loadWeekly(target, doctors); }
}

async function toggleWeekly(w, doctors, target) {
  const result = await previewThenApply((w.active ? '停用' : '啟用') + '週班表：' + w.doctorName + ' ' + WEEKDAY_ISO[w.weekday] + ' ' + slotName(w.timeSlot),
    (dryRun) => api('PATCH', '/admin/weekly-schedules/' + w.id + '/active?dryRun=' + dryRun, { active: !w.active }));
  if (result) { toast('已' + (w.active ? '停用' : '啟用'), 'ok'); loadWeekly(target, doctors); }
}

// ===== 休診日 =====
let holidayYear = new Date().getFullYear();

async function viewHolidays() {
  const target = el('div');
  const yearSelect = el('select', { 'aria-label': '年份', onchange: () => { holidayYear = Number(yearSelect.value); loadHolidays(target); } },
    [-1, 0, 1, 2].map((d) => {
      const y = new Date().getFullYear() + d;
      return el('option', { value: y, selected: y === holidayYear }, y + ' 年');
    }));
  page('休診日', [
    el('label', { class: 'inline-field' }, el('span', null, '年份'), yearSelect),
    el('button', { type: 'button', class: 'btn', onclick: () => addHoliday(target) }, '＋ 新增休診日'),
  ],
    el('div', { class: 'alert info compact' },
      el('p', null, '「國定假日」與「診所休診」當天不排診；新增時若當天已有診次，會自動停診並列出需要通知的病患。'),
      el('p', null, '國定假日請每年依政府公告新增。')),
    target);
  $('.card-head h2', app()).classList.add('week-title');
  loadHolidays(target);
}

async function loadHolidays(target) {
  try {
    const list = (await api('GET', '/admin/holidays?year=' + holidayYear)).data;
    if (list.length === 0) {
      clear(target, el('div', { class: 'card' }, el('p', { class: 'empty' }, holidayYear + ' 年尚未設定休診日。')));
      return;
    }
    clear(target, el('div', { class: 'card' }, el('div', { class: 'table-wrap' }, el('table', null,
      el('thead', null, el('tr', null, el('th', null, '日期'), el('th', null, '名稱'), el('th', null, '類型'), el('th', null, ''))),
      el('tbody', null, list.map((h) => el('tr', { class: h.date < todayIso() ? 'dim' : null },
        el('td', { class: 'nowrap' }, fmtDate(h.date)),
        el('td', null, h.name),
        el('td', null, HOLIDAY_TYPES[h.type] || h.type),
        el('td', null, h.date >= todayIso()
          ? el('button', { type: 'button', class: 'btn small danger secondary', onclick: () => deleteHoliday(h, target) }, '刪除')
          : null))))))));
  } catch (e) {
    handleError(e, target);
  }
}

async function addHoliday(target) {
  const form = el('form', null,
    el('label', { class: 'field' }, el('span', null, '日期'), el('input', { type: 'date', name: 'date', min: todayIso() })),
    el('label', { class: 'field' }, el('span', null, '名稱'), el('input', { type: 'text', name: 'name', maxlength: 100, placeholder: '例如：中秋節、醫師進修' })),
    el('label', { class: 'field' }, el('span', null, '類型'), el('select', { name: 'type' },
      Object.entries(HOLIDAY_TYPES).map(([k, v]) => el('option', { value: k, selected: k === 'CLINIC_CLOSED' }, v)))));
  const result = await openDialog({
    title: '新增休診日',
    body: form,
    buttons: [{ label: '返回', value: null, class: 'secondary' }, { label: '新增', value: true }],
    onConfirm: async () => {
      const v = formValues(form);
      if (!v.date || !v.name) throw new Error('請填寫日期與名稱');
      return (await api('POST', '/admin/holidays', v)).data;
    },
  });
  if (!result) return;
  holidayYear = Number(result.holiday.date.slice(0, 4));
  viewHolidays();
  if (result.closedSchedules && result.closedSchedules.length > 0) {
    await openDialog({ title: '已新增，當天診次已停診', body: closedSchedulesView(result.closedSchedules) });
  } else {
    toast('休診日已新增', 'ok');
  }
}

async function deleteHoliday(h, target) {
  if (!await confirmDialog('刪除休診日', '刪除「' + fmtDate(h.date) + ' ' + h.name + '」後，當天會依週班表恢復排診。', '刪除', true)) return;
  try {
    const result = (await api('DELETE', '/admin/holidays/' + h.id)).data;
    loadHolidays(target);
    if (result.plan && (result.plan.created.length || result.plan.reopened.length)) {
      await openDialog({ title: '已刪除', body: planView(result.plan) });
    } else {
      toast('已刪除', 'ok');
    }
  } catch (e) { handleError(e); }
}

// ===== 診所設定（含首次設定） =====
async function viewSettings(setupMode) {
  let s;
  try { s = (await api('GET', '/admin/settings')).data; } catch (e) { return handleError(e, app()); }
  const slots = Object.fromEntries(s.timeSlots.map((t) => [t.timeSlot, t]));
  const form = el('form', null,
    el('label', { class: 'field' }, el('span', null, '診所名稱'), el('input', { type: 'text', name: 'clinicName', maxlength: 100, value: s.clinicName })),
    el('fieldset', { class: 'field' }, el('legend', null, '看診星期'),
      el('div', { class: 'checks' }, [1, 2, 3, 4, 5, 6, 7].map((n) => el('label', { class: 'choice' },
        el('input', { type: 'checkbox', name: 'weekday', value: n, checked: s.openWeekdays.includes(n) }), WEEKDAY_ISO[n])))),
    el('div', { class: 'row top' },
      el('label', { class: 'field' }, el('span', null, '開放預約週數'), el('input', { type: 'number', name: 'weeksAhead', min: 1, max: 26, value: s.weeksAhead }),
        el('small', { class: 'hint' }, '病患可預約幾週內的門診（1–26）')),
      el('label', { class: 'field' }, el('span', null, '預設名額'), el('input', { type: 'number', name: 'defaultCapacity', min: 1, value: s.defaultCapacity })),
      el('label', { class: 'field' }, el('span', null, '名額上限'), el('input', { type: 'number', name: 'maxCapacity', min: 1, max: 500, value: s.maxCapacity }))),
    el('h3', null, '時段與網路掛號截止時間'),
    el('p', { class: 'muted small' }, '截止時間指看診當天幾點後，病患不能再網路掛號或取消。'),
    el('div', { class: 'table-wrap' }, el('table', null,
      el('thead', null, el('tr', null, el('th', null, '時段'), el('th', null, '開始'), el('th', null, '結束'), el('th', null, '掛號／取消截止'))),
      el('tbody', null, SLOT_ORDER.map((slot) => el('tr', null,
        el('td', { class: 'nowrap' }, slotName(slot)),
        el('td', null, el('input', { type: 'time', name: slot + '.startTime', value: fmtTime(slots[slot].startTime) })),
        el('td', null, el('input', { type: 'time', name: slot + '.endTime', value: fmtTime(slots[slot].endTime) })),
        el('td', null, el('input', { type: 'time', name: slot + '.bookingCutoff', value: fmtTime(slots[slot].bookingCutoff) })))))))
    ,
    el('div', { class: 'actions' }, el('button', { type: 'submit', class: 'btn' }, setupMode ? '預覽並完成設定' : '預覽並儲存')));

  form.addEventListener('submit', async (e) => {
    e.preventDefault();
    const v = formValues(form);
    const body = {
      clinicName: v.clinicName,
      openWeekdays: [...form.querySelectorAll('input[name=weekday]:checked')].map((c) => Number(c.value)),
      weeksAhead: Number(v.weeksAhead),
      defaultCapacity: Number(v.defaultCapacity),
      maxCapacity: Number(v.maxCapacity),
      timeSlots: SLOT_ORDER.map((slot) => ({
        timeSlot: slot, startTime: v[slot + '.startTime'], endTime: v[slot + '.endTime'], bookingCutoff: v[slot + '.bookingCutoff'],
      })),
    };
    if (!body.clinicName) return toast('請填寫診所名稱', 'danger');
    if (body.openWeekdays.length === 0) return toast('請至少選擇一個看診星期', 'danger');
    const result = await previewThenApply('確認診所設定', (dryRun) => api('PUT', '/admin/settings?dryRun=' + dryRun, body));
    if (!result) return;
    admin.me.clinicName = result.settings.clinicName;
    admin.me.setupCompleted = true;
    toast('設定已儲存', 'ok');
    if (setupMode) {
      setChrome(true);
      location.hash = 'doctors';
      route();
      toast('下一步：新增醫師，再設定週班表', 'ok');
    } else {
      setChrome(true);
    }
  });

  if (setupMode) {
    setChrome(false);
    clear(app(), el('div', { class: 'narrow' },
      el('h2', null, '歡迎使用！請先完成診所基本設定'),
      alertBox('info', el('p', null, '完成後的步驟：① 新增醫師 → ② 設定醫師週班表 → 系統自動產生可掛號的診次。以後都可以在「診所設定」修改。')),
      el('div', { class: 'card' }, form)));
  } else {
    page('診所設定', null, el('div', { class: 'card' }, form));
  }
}

// ===== 帳號 =====
function passwordForm(onDone, forced) {
  const message = el('div');
  const form = el('form', null,
    el('label', { class: 'field' }, el('span', null, '目前密碼'), el('input', { type: 'password', name: 'currentPassword', autocomplete: 'current-password' })),
    el('label', { class: 'field' }, el('span', null, '新密碼'), el('input', { type: 'password', name: 'newPassword', autocomplete: 'new-password', maxlength: 72 }),
      el('small', { class: 'hint' }, '8–72 個字元，需同時包含英文字母與數字。')),
    el('label', { class: 'field' }, el('span', null, '再輸入一次新密碼'), el('input', { type: 'password', name: 'confirm', autocomplete: 'new-password', maxlength: 72 })),
    message,
    el('button', { type: 'submit', class: 'btn' + (forced ? ' block' : '') }, '變更密碼'));
  form.addEventListener('submit', async (e) => {
    e.preventDefault();
    clear(message);
    const currentPassword = form.currentPassword.value;
    const newPassword = form.newPassword.value;
    if (newPassword !== form.confirm.value) return clear(message, alertBox('danger', '兩次輸入的新密碼不一致'));
    await busy(form.querySelector('button'), async () => {
      try {
        await api('PUT', '/admin/auth/password', { currentPassword, newPassword });
        form.reset();
        toast('密碼已變更', 'ok');
        onDone();
      } catch (err) {
        if (err.status === 401) return handleError(err);
        clear(message, alertBox('danger', err.message));
      }
    });
  });
  return form;
}

function renderForcedPassword() {
  setChrome(false);
  clear(app(), el('div', { class: 'center-box' },
    alertBox('warn', el('p', null, '為了安全，第一次登入請先設定只有您自己知道的新密碼。')),
    el('div', { class: 'card' }, el('h2', null, '設定新密碼'),
      passwordForm(async () => {
        admin.me = (await api('GET', '/admin/auth/me')).data;
        afterLogin();
      }, true))));
}

async function viewUsers() {
  const target = el('div');
  const isOwner = admin.me.owner;
  page('帳號',
    isOwner ? [el('button', { type: 'button', class: 'btn', onclick: () => addUser(target) }, '＋ 新增管理者')] : null,
    alertBox('info', el('p', null, isOwner
      ? '您是擁有者，可以新增或刪除其他管理者。每個帳號的密碼只有本人知道，任何人都無法查看或重設別人的密碼。'
      : '只有擁有者可以新增或刪除管理者。每個帳號的密碼只有本人知道；忘記密碼時，請擁有者刪除後重新建立您的帳號。')),
    el('div', { class: 'grid' },
      el('div', { class: 'card' }, el('h3', null, '變更我的密碼'), passwordForm(() => {})),
      el('div', null, target)));
  loadUsers(target);
}

async function loadUsers(target) {
  try {
    const users = (await api('GET', '/admin/users')).data;
    clear(target, el('div', { class: 'card' }, el('h3', null, '管理者帳號'), el('div', { class: 'table-wrap' }, el('table', null,
      el('thead', null, el('tr', null, el('th', null, '帳號'), el('th', null, '最後登入'), el('th', null, '狀態'), el('th', null, ''))),
      el('tbody', null, users.map((u) => el('tr', null,
        el('td', null, u.username,
          u.owner ? el('span', { class: 'badge warn' }, ' 擁有者') : null,
          u.username === admin.me.username ? el('span', { class: 'badge brand' }, ' 我') : null),
        el('td', { class: 'small' }, u.lastLoginAt ? fmtDateTime(u.lastLoginAt) : '尚未登入'),
        el('td', null,
          u.locked ? el('span', { class: 'badge danger' }, '暫時鎖定') : null,
          u.mustChangePassword ? el('span', { class: 'badge warn' }, '待改密碼') : null),
        el('td', null, !admin.me.owner || u.owner || u.username === admin.me.username ? null : el('div', { class: 'actions' },
          el('button', { type: 'button', class: 'btn small danger secondary', onclick: () => deleteUser(u, target) }, '刪除'))))))))));
  } catch (e) {
    handleError(e, target);
  }
}

async function addUser(target) {
  const form = el('form', null,
    el('label', { class: 'field' }, el('span', null, '帳號'), el('input', { type: 'text', name: 'username', maxlength: 50, autocomplete: 'off' }),
      el('small', { class: 'hint' }, '英文字母、數字與 . _ -')),
    el('label', { class: 'field' }, el('span', null, '初始密碼'), el('input', { type: 'password', name: 'password', maxlength: 72, autocomplete: 'new-password' }),
      el('small', { class: 'hint' }, '8–72 個字元，含英文字母與數字。請當面交給對方，並請對方立即登入改成自己的密碼。')));
  const ok = await openDialog({
    title: '新增管理者',
    body: form,
    buttons: [{ label: '返回', value: null, class: 'secondary' }, { label: '新增', value: true }],
    onConfirm: () => api('POST', '/admin/users', { username: form.username.value.trim(), password: form.password.value }),
  });
  if (ok) { toast('管理者已建立', 'ok'); loadUsers(target); }
}

async function deleteUser(u, target) {
  if (!await confirmDialog('刪除管理者', '確定刪除帳號「' + u.username + '」？刪除後無法復原。', '刪除', true)) return;
  try {
    await api('DELETE', '/admin/users/' + u.id);
    toast('已刪除', 'ok');
    loadUsers(target);
  } catch (e) { handleError(e); }
}

// ===== 操作紀錄 =====
const ACTION_NAMES = {
  DOCTOR_CREATE: '新增醫師', DOCTOR_UPDATE: '修改醫師', DOCTOR_ACTIVATE: '啟用醫師', DOCTOR_DEACTIVATE: '停用醫師',
  WEEKLY_CREATE: '新增週班表', WEEKLY_UPDATE: '修改週班表', WEEKLY_ACTIVATE: '啟用週班表', WEEKLY_DEACTIVATE: '停用週班表',
  SCHEDULE_CREATE: '新增診次', SCHEDULE_CLOSE: '停診', SCHEDULE_REOPEN: '恢復開診', SCHEDULE_CAPACITY: '修改名額', SCHEDULE_GENERATE: '排班',
  HOLIDAY_CREATE: '新增休診日', HOLIDAY_DELETE: '刪除休診日', SETTINGS_UPDATE: '修改設定',
  APPOINTMENT_CANCEL: '代為取消掛號',
  ADMIN_CREATE: '新增管理者', ADMIN_DELETE: '刪除管理者', ADMIN_RESET_PASSWORD: '重設密碼', ADMIN_PASSWORD_CHANGE: '變更密碼',
};

async function viewLogs(pageNo) {
  const p = typeof pageNo === 'number' ? pageNo : 0;
  try {
    const data = (await api('GET', '/admin/audit-logs?page=' + p + '&size=50')).data;
    const pages = Math.max(1, Math.ceil(data.total / data.size));
    page('操作紀錄', null, el('div', { class: 'card' },
      data.items.length === 0 ? el('p', { class: 'empty' }, '尚無紀錄。') : el('div', { class: 'table-wrap' }, el('table', null,
        el('thead', null, el('tr', null, el('th', null, '時間'), el('th', null, '帳號'), el('th', null, '操作'), el('th', null, '內容'))),
        el('tbody', null, data.items.map((l) => el('tr', null,
          el('td', { class: 'nowrap small' }, fmtDateTime(l.createdAt)),
          el('td', null, l.username),
          el('td', { class: 'nowrap' }, ACTION_NAMES[l.action] || l.action),
          el('td', { class: 'small' }, l.detail || '')))))),
      el('div', { class: 'actions' },
        el('button', { type: 'button', class: 'btn small secondary', disabled: p === 0, onclick: () => viewLogs(p - 1) }, '‹ 較新'),
        el('span', { class: 'muted small' }, '第 ' + (p + 1) + ' / ' + pages + ' 頁'),
        el('button', { type: 'button', class: 'btn small secondary', disabled: p + 1 >= pages, onclick: () => viewLogs(p + 1) }, '較舊 ›'))));
  } catch (e) {
    handleError(e, app());
  }
}
