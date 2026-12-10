/* 病患端：線上掛號、查詢／取消、醫師介紹、門診時間。不需帳號。 */
'use strict';

const state = {
  clinic: null,          // { clinicName, openWeekdays, timeSlots }
  month: null,           // 'YYYY-MM'
  openDates: new Set(),
  date: null,            // 選定日期
  slot: null,            // 選定診次（SlotView）
  step: 1,
  lookupIdentity: null,  // 查詢時輸入的身分資料（只存在記憶體）
};

const MAX_MONTHS_AHEAD = 6;

// ===== 啟動與分頁切換 =====
document.addEventListener('DOMContentLoaded', async () => {
  for (const tab of document.querySelectorAll('.tab')) {
    tab.addEventListener('click', () => { location.hash = tab.dataset.view; });
  }
  window.addEventListener('hashchange', route);
  try {
    state.clinic = (await api('GET', '/clinic/info')).data;
    document.title = state.clinic.clinicName + '｜網路掛號';
    $('#clinic-name').textContent = state.clinic.clinicName;
    $('#footer-name').textContent = state.clinic.clinicName;
  } catch (e) {
    clear($('#view-book'), alertBox('danger', '目前無法連線到掛號系統：' + e.message));
    return;
  }
  route();
});

function route() {
  const view = (location.hash || '#book').slice(1);
  const valid = ['book', 'lookup', 'doctors', 'hours'].includes(view) ? view : 'book';
  for (const tab of document.querySelectorAll('.tab')) {
    const active = tab.dataset.view === valid;
    tab.classList.toggle('active', active);
    tab.setAttribute('aria-selected', active ? 'true' : 'false');
  }
  for (const section of document.querySelectorAll('.view')) {
    section.classList.toggle('hidden', section.id !== 'view-' + valid);
  }
  if (valid === 'book') renderBook();
  if (valid === 'lookup') renderLookup();
  if (valid === 'doctors') renderDoctors();
  if (valid === 'hours') renderHours();
}

function slotSetting(slot) {
  return (state.clinic.timeSlots || []).find((s) => s.timeSlot === slot);
}

function slotLabel(slot) {
  const s = slotSetting(slot);
  return slotName(slot) + (s ? '（' + fmtTime(s.startTime) + '–' + fmtTime(s.endTime) + '）' : '');
}

// ===== 線上掛號 =====
function stepBar() {
  const names = ['選擇日期', '選擇醫師', '填寫資料', '完成'];
  return el('div', { class: 'steps', 'aria-label': '掛號步驟' }, names.map((n, i) =>
    el('span', { class: 'step' + (i + 1 === state.step ? ' active' : i + 1 < state.step ? ' done' : '') },
      (i + 1) + '. ' + n)));
}

function renderBook() {
  if (state.step === 4) return; // 完成畫面保留，直到使用者按「再掛一筆」
  state.step = state.slot ? 3 : state.date ? 2 : 1;
  if (state.step === 3) return renderForm();
  const root = $('#view-book');
  clear(root, stepBar(), el('div', { class: 'card', id: 'calendar-card' }), el('div', { id: 'slots-area' }));
  if (!state.month) state.month = todayIso().slice(0, 7);
  loadMonth();
  if (state.date) loadSlots(state.date);
}

function monthOffset(month, delta) {
  const [y, m] = month.split('-').map(Number);
  const d = new Date(y, m - 1 + delta, 1);
  return d.getFullYear() + '-' + pad(d.getMonth() + 1);
}

async function loadMonth() {
  const card = $('#calendar-card');
  clear(card, el('p', { class: 'muted' }, '載入可掛號日期…'));
  try {
    const dates = (await api('GET', '/schedules/dates?month=' + state.month)).data;
    state.openDates = new Set(dates.map((d) => d.date));
    renderCalendar();
  } catch (e) {
    clear(card, alertBox('danger', e.message));
  }
}

function renderCalendar() {
  const card = $('#calendar-card');
  const current = todayIso().slice(0, 7);
  const [y, m] = state.month.split('-').map(Number);
  const first = new Date(y, m - 1, 1);
  const daysInMonth = new Date(y, m, 0).getDate();
  const today = todayIso();

  const cells = WEEKDAY_SHORT.map((d) => el('div', { class: 'dow' }, d));
  for (let i = 0; i < first.getDay(); i++) cells.push(el('div'));
  for (let day = 1; day <= daysInMonth; day++) {
    const iso = state.month + '-' + pad(day);
    const open = state.openDates.has(iso);
    const cls = 'day' + (open ? ' open' : '') + (iso === state.date ? ' selected' : '') + (iso === today ? ' today' : '');
    cells.push(open
      ? el('button', {
        type: 'button', class: cls, 'aria-label': fmtDate(iso) + ' 可掛號',
        onclick: () => { state.date = iso; state.slot = null; renderCalendar(); loadSlots(iso); },
      }, String(day), el('small', null, '可掛號'))
      : el('div', { class: cls, 'aria-hidden': 'true' }, String(day)));
  }

  clear(card,
    el('div', { class: 'cal-head' },
      el('button', {
        type: 'button', class: 'btn secondary small', disabled: state.month <= current,
        onclick: () => { state.month = monthOffset(state.month, -1); loadMonth(); },
      }, '‹ 上個月'),
      el('strong', null, y + ' 年 ' + m + ' 月'),
      el('button', {
        type: 'button', class: 'btn secondary small',
        disabled: state.month >= monthOffset(current, MAX_MONTHS_AHEAD),
        onclick: () => { state.month = monthOffset(state.month, 1); loadMonth(); },
      }, '下個月 ›')),
    el('div', { class: 'calendar' }, cells),
    state.openDates.size === 0
      ? el('p', { class: 'muted small', style: null }, '這個月份目前沒有可掛號的日期，請查看下個月。')
      : el('p', { class: 'muted small' }, '請點選有框線的日期。'),
  );
}

async function loadSlots(date) {
  const area = $('#slots-area');
  if (!area) return;
  clear(area, el('div', { class: 'card' }, el('p', { class: 'muted' }, '載入門診…')));
  try {
    const slots = (state.clinic.timeSlots || []).map((s) => s.timeSlot);
    const results = await Promise.all(slots.map((slot) =>
      api('GET', '/schedules/doctors?date=' + date + '&timeSlot=' + slot).then((r) => [slot, r.data])));
    const groups = results.filter(([, list]) => list.length > 0);
    const card = el('div', { class: 'card' },
      el('div', { class: 'card-head' }, el('h2', null, fmtDate(date) + ' 門診')));
    if (groups.length === 0) {
      card.appendChild(el('p', { class: 'muted' }, '這天沒有開放的門診。'));
    }
    for (const [slot, list] of groups) {
      card.appendChild(el('div', { class: 'slot-group' },
        el('div', { class: 'slot-title' }, el('h3', null, slotLabel(slot))),
        list.map(slotOption)));
    }
    clear(area, card);
    state.step = 2;
    refreshStepBar();
    card.scrollIntoView({ behavior: 'smooth', block: 'start' });
  } catch (e) {
    clear(area, alertBox('danger', e.message));
  }
}

function slotOption(s) {
  let status;
  if (s.available) status = el('span', { class: 'badge ok' }, '尚餘 ' + s.remainingCount + ' 名');
  else if (s.status === 'CLOSED') status = el('span', { class: 'badge danger' }, '停診');
  else if (s.remainingCount <= 0) status = el('span', { class: 'badge danger' }, '額滿');
  else status = el('span', { class: 'badge warn' }, '已截止');
  return el('div', { class: 'option' },
    el('div', { class: 'who' },
      el('strong', null, s.doctorName), s.doctorTitle ? ' ' + s.doctorTitle : '',
      el('div', { class: 'meta' },
        [s.department, '掛號截止：' + fmtDeadline(s.bookingDeadline, s.date)].filter(Boolean).join('・')),
      el('div', null, status)),
    el('button', {
      type: 'button', class: 'btn', disabled: !s.available,
      onclick: () => { state.slot = s; state.step = 3; renderForm(); },
    }, '選擇並填寫資料'));
}

function refreshStepBar() {
  const bar = $('#view-book .steps');
  if (bar) bar.replaceWith(stepBar());
}

function renderForm() {
  const s = state.slot;
  const root = $('#view-book');
  const today = todayIso();
  const phoneField = el('label', { class: 'field hidden', id: 'phone-field' },
    el('span', null, '手機號碼'),
    el('input', { type: 'tel', name: 'contact', inputmode: 'numeric', autocomplete: 'tel', placeholder: '09xxxxxxxx', maxlength: 12 }),
    el('small', { class: 'hint' }, '診所停診或異動時會以此號碼通知您。'));
  const message = el('div');

  const form = el('form', { novalidate: true },
    el('label', { class: 'field' }, el('span', null, '姓名'),
      el('input', { type: 'text', name: 'name', autocomplete: 'name', maxlength: 50, required: true })),
    el('label', { class: 'field' }, el('span', null, '身分證字號'),
      el('input', { type: 'text', name: 'nationalId', autocomplete: 'off', maxlength: 10, required: true, placeholder: 'A123456789' })),
    el('label', { class: 'field' }, el('span', null, '出生日期'),
      el('input', { type: 'date', name: 'birthDate', min: '1900-01-01', max: today, required: true }),
      el('small', { class: 'hint' }, '查詢或取消掛號時需要再次輸入。')),
    el('fieldset', { class: 'field' },
      el('legend', null, '聯絡電話'),
      el('label', { class: 'choice' },
        el('input', { type: 'radio', name: 'contactMode', value: 'KEEP', checked: true, onchange: togglePhone }),
        el('span', null, '沿用上次登記的電話')),
      el('label', { class: 'choice' },
        el('input', { type: 'radio', name: 'contactMode', value: 'UPDATE', onchange: togglePhone }),
        el('span', null, '第一次在本診所網路掛號，或要更換電話'))),
    phoneField,
    el('label', { class: 'choice' },
      el('input', { type: 'checkbox', name: 'consent', value: 'yes', required: true }),
      el('span', { class: 'small' }, '我同意診所為辦理掛號及看診通知之目的，蒐集並使用上述個人資料（',
        el('a', { href: '/privacy.html', target: '_blank', rel: 'noopener' }, '個人資料蒐集告知事項'), '）。')),
    message,
    el('div', { class: 'actions' },
      el('button', { type: 'button', class: 'btn secondary', onclick: () => { state.slot = null; renderBook(); } }, '‹ 重新選擇'),
      el('button', { type: 'submit', class: 'btn' }, '確認掛號')));

  function togglePhone() {
    const update = form.querySelector('input[name=contactMode]:checked').value === 'UPDATE';
    phoneField.classList.toggle('hidden', !update);
    if (update) phoneField.querySelector('input').focus();
  }

  form.addEventListener('submit', async (e) => {
    e.preventDefault();
    clear(message);
    const v = formValues(form);
    const nationalId = normalizeNationalId(v.nationalId);
    const contact = normalizePhone(v.contact);
    const problems = [];
    if (!v.name) problems.push('請填寫姓名');
    if (!isNationalIdFormat(nationalId)) problems.push('身分證字號格式不正確');
    if (!v.birthDate || v.birthDate > today) problems.push('請填寫正確的出生日期');
    if (v.contactMode === 'UPDATE' && !isMobile(contact)) problems.push('手機號碼需為 09 開頭的 10 碼數字');
    if (!v.consent) problems.push('請勾選同意個人資料使用');
    if (problems.length) {
      clear(message, alertBox('danger', el('p', null, problems.join('；'))));
      return;
    }
    const submit = form.querySelector('button[type=submit]');
    await busy(submit, async () => {
      try {
        const result = await api('POST', '/appointments', {
          doctorScheduleId: s.scheduleId,
          patient: {
            name: v.name,
            nationalId,
            birthDate: v.birthDate,
            contactMode: v.contactMode,
            contact: v.contactMode === 'UPDATE' ? contact : null,
          },
        });
        renderDone(result.data);
      } catch (err) {
        if (err.code === 'CONTACT_REQUIRED') {
          form.querySelector('input[value=UPDATE]').checked = true;
          togglePhone();
        }
        const retry = ['APPOINTMENT_FULL', 'BOOKING_CLOSED', 'SCHEDULE_CLOSED', 'DOCTOR_INACTIVE', 'SCHEDULE_EXPIRED'].includes(err.code);
        clear(message, alertBox('danger', el('p', null, err.message),
          retry ? el('button', { type: 'button', class: 'btn small secondary', onclick: () => { state.slot = null; renderBook(); } }, '選擇其他門診') : null));
      }
    });
  });

  clear(root, stepBar(),
    el('div', { class: 'card narrow' },
      el('h2', null, '確認門診'),
      el('dl', { class: 'summary' },
        el('dt', null, '日期'), el('dd', null, fmtDate(s.date)),
        el('dt', null, '時段'), el('dd', null, slotLabel(s.timeSlot)),
        el('dt', null, '醫師'), el('dd', null, s.doctorName + (s.doctorTitle ? ' ' + s.doctorTitle : '')),
        s.department ? [el('dt', null, '科別'), el('dd', null, s.department)] : null,
        el('dt', null, '掛號截止'), el('dd', null, fmtDeadline(s.bookingDeadline, s.date)))),
    el('div', { class: 'card narrow' }, el('h2', null, '填寫掛號資料'), form));
  form.querySelector('input[name=name]').focus();
}

function appointmentSummary(a) {
  return el('dl', { class: 'summary' },
    el('dt', null, '日期'), el('dd', null, fmtDate(a.appointmentDate)),
    el('dt', null, '時段'), el('dd', null, slotName(a.timeSlot) + '（' + fmtTime(a.slotStartTime) + '–' + fmtTime(a.slotEndTime) + '）'),
    el('dt', null, '醫師'), el('dd', null, a.doctorName + (a.doctorTitle ? ' ' + a.doctorTitle : '')),
    a.department ? [el('dt', null, '科別'), el('dd', null, a.department)] : null,
    el('dt', null, '病患'), el('dd', null, a.patientName),
    el('dt', null, '取消期限'), el('dd', null, fmtDeadline(a.cancelDeadline, a.appointmentDate)),
    el('dt', null, '掛號編號'), el('dd', { class: 'mono small' }, a.appointmentId));
}

function renderDone(a) {
  state.step = 4;
  const root = $('#view-book');
  clear(root, stepBar(),
    el('div', { class: 'card narrow' },
      alertBox('ok', el('p', null, '掛號成功！')),
      el('p', { class: 'muted' }, '您的看診號碼'),
      el('p', { class: 'big-number' }, a.queueNumber + ' 號'),
      appointmentSummary(a),
      el('p', { class: 'muted small' },
        '查詢或取消掛號時，請輸入相同的姓名、身分證字號與出生日期。建議截圖保存本頁。'),
      el('div', { class: 'actions' },
        el('button', {
          type: 'button', class: 'btn',
          onclick: () => { state.step = 1; state.slot = null; state.date = null; renderBook(); },
        }, '再掛一筆'))));
  root.scrollIntoView({ behavior: 'smooth', block: 'start' });
}

// ===== 查詢／取消 =====
function renderLookup() {
  const root = $('#view-lookup');
  if (root.dataset.ready) return;
  root.dataset.ready = '1';
  const results = el('div', { id: 'lookup-results' });
  const form = el('form', { novalidate: true },
    el('label', { class: 'field' }, el('span', null, '姓名'),
      el('input', { type: 'text', name: 'name', autocomplete: 'name', maxlength: 50 })),
    el('label', { class: 'field' }, el('span', null, '身分證字號'),
      el('input', { type: 'text', name: 'nationalId', autocomplete: 'off', maxlength: 10 })),
    el('label', { class: 'field' }, el('span', null, '出生日期'),
      el('input', { type: 'date', name: 'birthDate', min: '1900-01-01', max: todayIso() })),
    el('div', { class: 'actions' }, el('button', { type: 'submit', class: 'btn block' }, '查詢我的掛號')));

  form.addEventListener('submit', async (e) => {
    e.preventDefault();
    const v = formValues(form);
    const identity = { name: v.name, nationalId: normalizeNationalId(v.nationalId), birthDate: v.birthDate };
    if (!identity.name || !isNationalIdFormat(identity.nationalId) || !identity.birthDate) {
      clear(results, alertBox('danger', '請完整填寫姓名、正確的身分證字號與出生日期。'));
      return;
    }
    state.lookupIdentity = identity;
    await busy(form.querySelector('button[type=submit]'), () => searchAppointments());
  });

  clear(root,
    el('div', { class: 'card narrow' },
      el('h2', null, '查詢／取消掛號'),
      el('p', { class: 'muted small' }, '請輸入掛號時填寫的資料。只會顯示尚未看診的有效掛號。'),
      form),
    el('div', { class: 'narrow' }, results));
}

async function searchAppointments() {
  const results = $('#lookup-results');
  try {
    const list = (await api('POST', '/appointments/search', state.lookupIdentity)).data;
    if (list.length === 0) {
      clear(results, el('div', { class: 'card' }, el('p', { class: 'empty' },
        '查無有效掛號。請確認姓名、身分證字號與出生日期是否與掛號時相同。')));
      return;
    }
    clear(results, el('h2', null, '我的掛號（' + list.length + ' 筆）'), list.map(appointmentCard));
  } catch (e) {
    clear(results, alertBox('danger', e.message));
  }
}

function appointmentCard(a) {
  const closed = a.scheduleStatus === 'CLOSED';
  return el('div', { class: 'card' },
    el('div', { class: 'card-head' },
      el('h3', null, fmtDate(a.appointmentDate) + ' ' + slotName(a.timeSlot)),
      closed ? el('span', { class: 'badge danger' }, '停診') : el('span', { class: 'badge brand' }, a.queueNumber + ' 號')),
    closed ? alertBox('warn', '此診次已停診' + (a.closureReason ? '：' + a.closureReason : '') + '。如有疑問請來電診所。') : null,
    appointmentSummary(a),
    el('div', { class: 'actions' },
      a.cancellable
        ? el('button', { type: 'button', class: 'btn danger secondary', onclick: (e) => cancelAppointment(a, e.currentTarget) }, '取消這筆掛號')
        : el('span', { class: 'muted small' }, '已超過網路取消期限，如需取消請來電診所。')));
}

async function cancelAppointment(a, button) {
  const ok = await confirmDialog('確定取消掛號？',
    fmtDate(a.appointmentDate) + ' ' + slotName(a.timeSlot) + '，' + a.doctorName + '，' + a.queueNumber + ' 號。取消後無法復原，名額會釋出給其他病患。',
    '確定取消', true);
  if (!ok) return;
  await busy(button, async () => {
    try {
      await api('POST', '/appointments/' + encodeURIComponent(a.appointmentId) + '/cancel', state.lookupIdentity);
      toast('已取消掛號', 'ok');
      await searchAppointments();
    } catch (e) {
      toast(e.message, 'danger');
    }
  });
}

// ===== 醫師介紹 =====
async function renderDoctors() {
  const root = $('#view-doctors');
  if (root.dataset.ready) return;
  clear(root, el('p', { class: 'muted' }, '載入中…'));
  try {
    const doctors = (await api('GET', '/doctors')).data;
    root.dataset.ready = '1';
    clear(root, el('h2', null, '醫師介紹'),
      doctors.length === 0 ? el('p', { class: 'muted' }, '尚無醫師資料。') : null,
      el('div', { class: 'grid' }, doctors.map((d) => el('div', { class: 'card doctor-card' },
        el('h3', null, d.name, d.title ? el('span', { class: 'muted small' }, ' ' + d.title) : null),
        d.department ? el('span', { class: 'badge brand' }, d.department) : null,
        d.specialty ? el('p', { class: 'small' }, el('strong', null, '專長：'), d.specialty) : null,
        d.intro ? el('p', { class: 'intro small muted' }, d.intro) : null))));
  } catch (e) {
    clear(root, alertBox('danger', e.message));
  }
}

// ===== 門診時間 =====
function renderHours() {
  const root = $('#view-hours');
  const c = state.clinic;
  const open = (c.openWeekdays || []).map((d) => WEEKDAY_ISO[DOW_TO_ISO[d]]).join('、');
  clear(root, el('div', { class: 'card narrow' },
    el('h2', null, '門診時間'),
    el('p', null, '看診日：', el('strong', null, open || '—')),
    el('div', { class: 'table-wrap' }, el('table', null,
      el('thead', null, el('tr', null, el('th', null, '時段'), el('th', null, '看診時間'), el('th', null, '網路掛號／取消截止'))),
      el('tbody', null, (c.timeSlots || []).map((s) => el('tr', null,
        el('td', null, slotName(s.timeSlot)),
        el('td', null, fmtTime(s.startTime) + '–' + fmtTime(s.endTime)),
        el('td', null, '看診當天 ' + fmtTime(s.bookingCutoff))))))),
    el('p', { class: 'muted small' }, '國定假日及診所公告休診日不看診；實際開診以「線上掛號」頁面顯示為準。')));
}
