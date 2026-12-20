/*
 * GUET 课程表适配脚本（拾光课程表 v2 脚本接口）
 * 学校：桂林电子科技大学（GUET）· 新版教务（SupWisdom，/student/for-std/...）
 *
 * 入口（逆向自 GUET课程表 v7.36.2 Http/UrlProcess.java + URLBases.java）：
 *   新版教务 LAN : https://bkjwtest.guet.edu.cn （学生端 /student/home）
 *   新版教务 WAN : https://v.guet.edu.cn/https/77726476706e69737468656265737421f2fc4b8b33357b44300f9ca98c1b2631e4350e37
 *   智慧校园/融合门户 : pcportal.guet.edu.cn（门户内有"本科教学信息平台学生端"入口，需点它才带 SSO 票据）
 *   旧地址 http://172.16.13.22 → bkjw.guet.edu.cn（直连会 CAS 死循环，勿用）
 *
 * 课表接口：GET {base}student/for-std/course-table/semester/{id}/print-data?hasExperiment=true&semesterId={id}
 *
 * 关键行为：
 *  1) 会话可用 → 直接静默导入（Auto 模式不弹确认框）；
 *  2) 拿不到会话且页面是**门户** → 自动点击门户里的"本科教学信息平台"入口（携带正确 SSO 票据）；
 *  3) 都不行才按网络环境跳转（WebVPN 域内绝不跳内网地址）；
 *  4) 导入后写入学年配置（semesterStartDate / semesterTotalWeeks），否则课表永远停在第 1 周。
 */
(function () {
  'use strict';

  const B = window.shiguangBridge;
  const BP = window.shiguangBridgePromise;
  const AUTO = !!window.__shiguangAutoImport;

  const NAV_KEY = 'shiguang_guet_nav_count';
  const JIAOWU_HOME = 'https://bkjwtest.guet.edu.cn/student/home';
  const JIAOWU_HOSTS = ['bkjwtest.guet.edu.cn', 'bkjw.guet.edu.cn'];
  const VPN_KEY = 'shiguang_guet_vpn_prefix';   // 动态记住 WebVPN 前缀（不同账号可能不同）

  // ---------- 基础 ----------
  function log(m) { try { console.log('[GUET] ' + m); } catch (e) { } }
  function toast(m) { try { B.showToast(m); } catch (e) { } }
  function isVpnOrigin() { return /v\.guet\.edu\.cn$/i.test(location.hostname); }
  /** 动态识别 WebVPN 前缀：地址栏 → 页面资源 src/href → sessionStorage 记忆 */
  function vpnPrefix() {
    const m = location.pathname.match(/^\/(https?)\/[0-9a-fA-F]{16,}\//);
    if (m) { try { sessionStorage.setItem(VPN_KEY, m[0]); } catch (e) { } return m[0]; }
    try {
      const nodes = document.querySelectorAll('img[src*="/https/"],img[src*="/http/"],script[src*="/https/"],link[href*="/https/"],link[href*="/http/"]');
      for (let i = 0; i < nodes.length; i++) {
        const v = nodes[i].getAttribute('src') || nodes[i].getAttribute('href') || '';
        const mm = v.match(/\/(https?)\/[0-9a-fA-F]{16,}\//);
        if (mm) { sessionStorage.setItem(VPN_KEY, mm[0]); log('从页面资源识别 WebVPN 前缀：' + mm[0]); return mm[0]; }
      }
    } catch (e) { }
    try { return sessionStorage.getItem(VPN_KEY) || '/'; } catch (e) { return '/'; }
  }

  function isWebVpnPage() {
    try {
      if (document.querySelector('.wrdvpn-navbar__title')) return true;
      return /桂林电子科技大学WebVPN/.test(document.title || '');
    } catch (e) { return false; }
  }
  function report(title, content) {
    log(title + ' | ' + content);
    if (AUTO) { toast(title); return Promise.resolve(false); }
    return BP.showAlert(title, content, '我知道了');
  }

  async function httpText(url) {
    const r = await fetch(url, {
      method: 'GET', credentials: 'include', redirect: 'follow',
      headers: { 'Accept': 'application/json, text/plain, text/html, */*' }
    });
    return { ok: r.ok, status: r.status, text: await r.text(), url: r.url || url };
  }

  function isLoginPage(text) {
    if (!text) return false;
    const head = String(text).slice(0, 4000);
    return /authserver|pwdEncryptSalt|统一身份认证|请输入学号/.test(head) &&
      !/studentTableVms|for-std\/student-info/.test(head);
  }

  // ---------- 元素点击（严格按用户给定的判断原则）----------
  function oncePerPage(tag) {
    const key = '__guet_clicked_' + tag;
    if (window[key]) return false;
    window[key] = true;
    return true;
  }

  function q(selector) {
    try { return (typeof document !== 'undefined' && document.querySelector) ? document.querySelector(selector) : null; }
    catch (e) { return null; }
  }

  function findByText(selector, text) {
    try {
      const nodes = document.querySelectorAll(selector);
      for (let i = 0; i < nodes.length; i++) {
        const hay = ((nodes[i].getAttribute && (nodes[i].getAttribute('title') || '')) || '') + ' ' + (nodes[i].textContent || '');
        if (hay.indexOf(text) >= 0) return nodes[i];
      }
    } catch (e) { }
    return null;
  }

  /** 进入教务后：打开课表（逻辑不变） */
  function clickCourseTableShortcut() {
    if (!oncePerPage('table')) return false;
    const a = q('a[href="/student/for-std/course-table"]')
      || q('a[href*="for-std/course-table"]')
      || q('.shortcutDiv[id*="02.04.03"]');
    if (a) { log('点击"我的课表"入口'); toast('正在打开我的课表…'); a.click(); return true; }
    const n = findByText('a,span,div', '我的课表');
    if (n && n.click) { n.click(); log('点击"我的课表"（文字匹配）'); return true; }
    return false;
  }

  /** 等待"正在加载数据"之类的遮罩消失（最多 waitMs） */
  function waitLoadingGone(waitMs) {
    return new Promise(function (resolve) {
      const started = Date.now();
      const tick = function () {
        let busy = false;
        try {
          busy = /正在加载|加载中|请稍候/.test(document.body ? document.body.innerText || '' : '');
        } catch (e) { busy = false; }
        if (!busy || Date.now() - started > waitMs) { resolve(); return; }
        setTimeout(tick, 400);
      };
      tick();
    });
  }

  // ---------- 跳转教务（第七版逻辑：不做门户元素点击）----------
  /** 跳转教务：WebVPN 域内走 WebVPN 包装地址，否则跳内网学生端。 */
  function gotoJiaowu(reason) {
    // 静默模式（页面加载后自动重跑）**绝不导航**，否则会"跳转→加载→再跳"死循环
    if (AUTO) {
      log('静默模式：未取到教务会话，等待用户手动导入（不导航）。原因：' + reason);
      return;
    }
    // 手动模式下也限制导航次数，避免任何情况的循环
    let navCount = 0;
    try {
      navCount = parseInt(sessionStorage.getItem(NAV_KEY) || '0', 10) || 0;
      if (navCount >= 2) {
        log('导航次数已达上限（' + navCount + '），停止跳转，避免循环。原因：' + reason);
        report('无法自动进入教务系统',
          '已尝试跳转 ' + navCount + ' 次仍未进入。请手动打开教务课表页面后再点「执行导入」。\n\n最后原因：' + reason);
        return;
      }
      sessionStorage.setItem(NAV_KEY, String(navCount + 1));
    } catch (e) { }

    if (isVpnOrigin() && vpnPrefix() === '/') {
      // WebVPN 页但还没拿到教务前缀：不跳转（等用户/脚本点「智慧校园」），避免无效跳转
      log('WebVPN 页未识别到教务前缀，暂不跳转（应点击「智慧校园」进入）');
      toast('请在当前页面点击「智慧校园」进入');
      return;
    }
    const target = isVpnOrigin() ? (location.origin + vpnPrefix() + 'student/home') : JIAOWU_HOME;
    log('跳转教务(' + (navCount + 1) + '/2)：' + target + '（' + reason + '）');
    toast('正在进入教务系统…');
    location.href = target;
  }

  // ---------- 入口探测 ----------
  function candidateBases() {
    const out = [];
    const push = function (u) { if (u && out.indexOf(u) < 0) out.push(u); };
    push(location.origin + vpnPrefix());
    if (isVpnOrigin()) push(location.origin + vpnPrefix());
    if (JIAOWU_HOSTS.indexOf(location.hostname) >= 0) push(location.origin + '/');
    return out;
  }

  async function probeBase(base) {
    try {
      const r = await httpText(base + 'student/for-std/student-info');
      if (!r.ok || isLoginPage(r.text)) return null;
      const t = (r.text || '').trim();
      if (t.startsWith('{') || t.startsWith('[')) { try { JSON.parse(t); return 'json'; } catch (e) { } }
      if (/for-std|course-table|student-info/.test(r.text)) return 'html';
      return null;
    } catch (e) { return null; }
  }

  async function resolveBase() {
    const tried = [];
    const bases = candidateBases();
    for (let i = 0; i < bases.length; i++) {
      const kind = await probeBase(bases[i]);
      tried.push(bases[i] + ' → ' + (kind || '不可用'));
      if (kind) return { base: bases[i], tried: tried };
    }
    return { base: null, tried: tried };
  }

  // ---------- 学期 ----------
  async function loadCourseTablePage(base) {
    try { return (await httpText(base + 'student/for-std/course-table')).text || ''; }
    catch (e) { log('课表页获取失败：' + (e && e.message)); return ''; }
  }

  function parseSemesters(html) {
    const found = new Map();
    let m;
    const optRe = /<option[^>]+value=["']?(\d{3,})["']?[^>]*>([^<]{0,60})<\/option>/gi;
    while ((m = optRe.exec(html)) !== null) {
      const label = m[2].replace(/\s+/g, ' ').trim();
      if (label) found.set(m[1], label);
    }
    const varRe = /semesterId["']?\s*[:=]\s*["']?(\d{3,})/gi;
    while ((m = varRe.exec(html)) !== null) { if (!found.has(m[1])) found.set(m[1], '学期 ' + m[1]); }
    const list = [];
    found.forEach(function (label, id) { list.push({ id: id, label: label }); });
    return list;
  }

  // ---------- 课表 ----------
  async function fetchCourses(base, semesterId) {
    const url = base + 'student/for-std/course-table/semester/' + semesterId +
      '/print-data?hasExperiment=true&semesterId=' + semesterId;
    const r = await httpText(url);
    let data;
    try { data = JSON.parse(r.text); } catch (e) { throw new Error('课表接口未返回 JSON（学期 ' + semesterId + '）'); }
    const vms = data && data.studentTableVms;
    if (!Array.isArray(vms) || !vms.length) return { courses: [], raw: data };

    const activities = vms[0].activities || [];
    const courses = [];
    for (let i = 0; i < activities.length; i++) {
      const a = activities[i];
      if (!a) continue;
      const weeks = Array.isArray(a.weekIndexes)
        ? a.weekIndexes.map(function (v) { return parseInt(v, 10); }).filter(function (v) { return v > 0 && v < 40; })
        : [];
      const day = parseInt(a.weekday, 10);
      const startSection = parseInt(a.startUnit, 10);
      const endSection = parseInt(a.endUnit, 10);
      if (!weeks.length || !day || !startSection || !endSection) continue;

      const pos = [];
      if (a.roomDescribe) pos.push(String(a.roomDescribe));
      if (a.room) pos.push(String(a.room));
      if (a.roomCode) pos.push(String(a.roomCode));

      const course = {
        name: String(a.courseName || a.lessonCode || '未知课程'),
        teacher: Array.isArray(a.teachers) ? a.teachers.filter(Boolean).join(',') : '',
        position: pos.join(' '),
        day: day,
        startSection: startSection,
        endSection: endSection,
        weeks: weeks
      };
      const credit = parseFloat(a.credits);
      if (isFinite(credit)) course.credit = credit;
      courses.push(course);
    }
    return { courses: courses, raw: data, activities: activities };
  }

  async function pickSemesterAndCourses(base, semesters) {
    const candidates = semesters.slice(0, 3);
    for (let i = 0; i < candidates.length; i++) {
      const res = await fetchCourses(base, candidates[i].id)
        .catch(function (e) { log('学期 ' + candidates[i].id + ' 失败：' + (e && e.message)); return null; });
      if (res && res.courses.length) return { semester: candidates[i], courses: res.courses, raw: res.raw, activities: res.activities };
    }
    if (AUTO) return { semester: null, courses: [], raw: null, activities: [] };
    const manual = await BP.showPrompt('选择要导入的学期',
      '未能自动取到课表。请打开教务课表页面，把地址栏 semesterId= 后面的数字填入：', '', 'validateSemesterId');
    if (!manual) return { semester: null, courses: [], raw: null, activities: [] };
    const res = await fetchCourses(base, manual).catch(function () { return null; });
    return { semester: { id: manual, label: '学期 ' + manual }, courses: (res && res.courses) || [], raw: res && res.raw, activities: res && res.activities };
  }


  // ---------- 节号映射：教务节号 → 官方小节号 ----------
  function toMinutes(hhmm) {
    const p = String(hhmm || '').split(':');
    const h = parseInt(p[0], 10), m = parseInt(p[1], 10);
    if (!isFinite(h) || !isFinite(m)) return null;
    return h * 60 + m;
  }
  function parseClock(raw) {
    const s = String(raw == null ? '' : raw).trim();
    if (!s || s === 'null') return null;
    const m = s.match(/(\d{1,2}):(\d{2})(?::\d{2})?/);
    if (m) { const h = +m[1], mi = +m[2]; if (h <= 23 && mi <= 59) return h * 60 + mi; }
    const d = s.replace(/\D/g, '');
    if (!d) return null;
    const n = parseInt(d, 10);
    if (d.length >= 3 && d.length <= 4 && n <= 2359) { const h = Math.floor(n / 100), mi = n % 100; if (h <= 23 && mi <= 59) return h * 60 + mi; }
    if (n <= 1439) return n;
    return null;
  }
  const BREAK_MIN = 5;

  /** 用 activities 的块时间建立映射，并重写课程节号 */
  function remapToOfficial(activities, courses) {
    const blocks = new Map();
    (activities || []).forEach(function (a) {
      if (!a) return;
      const bs = parseClock(a.startTime), be = parseClock(a.endTime);
      const from = parseInt(a.startUnit, 10), to = parseInt(a.endUnit, 10);
      if (bs == null || be == null || !from || !to || be <= bs) return;
      const k = from + '|' + to + '|' + bs + '|' + be;
      blocks.set(k, (blocks.get(k) || 0) + 1);
    });
    const unitStart = new Map(), unitEnd = new Map();
    blocks.forEach(function (weight, k) {
      const p = k.split('|');
      const from = +p[0], to = +p[1], bs = +p[2], be = +p[3];
      const n = to - from + 1;
      const per = n === 1 ? be - bs : Math.floor((be - bs - (n - 1) * BREAK_MIN) / n);
      if (per <= 0) return;
      for (let i = 0; i < n; i++) {
        const sMin = bs + i * (per + BREAK_MIN);
        if (!unitStart.has(from + i)) { unitStart.set(from + i, sMin); unitEnd.set(from + i, sMin + per); }
      }
    });
    const map = new Map();
    unitStart.forEach(function (sMin, unit) {
      let best = null, bestDiff = 1e9;
      OFFICIAL_SLOTS.forEach(function (o) {
        const d = Math.abs(toMinutes(o.startTime) - sMin);
        if (d < bestDiff) { bestDiff = d; best = o; }
      });
      if (best && bestDiff <= 10) map.set(unit, best.number);
    });
    const detail = [];
    map.forEach(function (v, k) { detail.push(k + '→' + v); });
    log('节号映射=' + detail.join(' ') + '；块型=' + Array.from(blocks.keys()).slice(0, 6).join(' '));

    courses.forEach(function (c) {
      if (map.has(c.startSection)) c.startSection = map.get(c.startSection);
      if (map.has(c.endSection)) c.endSection = map.get(c.endSection);
    });
    return map.size > 0;
  }

  // ---------- 学期开始日期（决定"当前周"）----------
  function normalizeDate(s) {
    const m = String(s || '').match(/(\d{4})[-/年.](\d{1,2})[-/月.](\d{1,2})/);
    if (!m) return null;
    return m[1] + '-' + ('0' + m[2]).slice(-2) + '-' + ('0' + m[3]).slice(-2);
  }

  function extractStartDate(html, data) {
    const keys = ['semesterStartDate', 'startDate', 'start_date', 'firstWeekStartDate', 'beginDate', 'semesterStart'];
    try {
      const stack = [data];
      let guard = 0;
      while (stack.length && guard++ < 400) {
        const o = stack.pop();
        if (!o || typeof o !== 'object') continue;
        for (const k in o) {
          if (keys.indexOf(k) >= 0) { const d = normalizeDate(o[k]); if (d) return d; }
          if (o[k] && typeof o[k] === 'object') stack.push(o[k]);
        }
      }
    } catch (e) { }
    const pats = [
      /第一周[^0-9]{0,24}(\d{4}[-/年.]\d{1,2}[-/月.]\d{1,2})/,
      /开始日期[^0-9]{0,12}(\d{4}[-/年.]\d{1,2}[-/月.]\d{1,2})/,
      /(\d{4}[-/年.]\d{1,2}[-/月.]\d{1,2})\s*[-~至]\s*\d{4}[-/年.]\d{1,2}/
    ];
    for (let i = 0; i < pats.length; i++) {
      const m = String(html || '').match(pats[i]);
      if (m) { const d = normalizeDate(m[1]); if (d) return d; }
    }
    return null;
  }

  /**
   * 兜底：教务页面通常会显示"第 N 周"，据此反推开学日期。
   * 开学日 = 本周一 − (N−1)×7 天（近似到周，足够让 App 显示正确周数）。
   */
  function deriveStartDateFromWeekText(html) {
    const m = String(html || '').match(/第\s*(\d{1,2})\s*周/);
    if (!m) return null;
    const n = parseInt(m[1], 10);
    if (!(n >= 1 && n <= 30)) return null;
    const now = new Date();
    const mondayOffset = (now.getDay() + 6) % 7; // 0 = 周一
    const monday = new Date(now.getFullYear(), now.getMonth(), now.getDate() - mondayOffset);
    const start = new Date(monday.getTime() - (n - 1) * 7 * 86400000);
    const p = function (v) { return ('0' + v).slice(-2); };
    const d = start.getFullYear() + '-' + p(start.getMonth() + 1) + '-' + p(start.getDate());
    log('由页面"第' + n + '周"反推开学日期：' + d);
    return d;
  }

  // ---------- 作息 ----------
  // 官方《桂林电子科技大学作息时间表（花江校区）》2025 版标准，11 小节（观测到教务节号下午起 +1，需映射）
  const OFFICIAL_SLOTS = [
    { number: 1, startTime: '08:25', endTime: '09:10' }, { number: 2, startTime: '09:15', endTime: '10:00' },
    { number: 3, startTime: '10:25', endTime: '11:10' }, { number: 4, startTime: '11:15', endTime: '12:00' },
    { number: 5, startTime: '14:30', endTime: '15:15' }, { number: 6, startTime: '15:20', endTime: '16:05' },
    { number: 7, startTime: '16:30', endTime: '17:15' }, { number: 8, startTime: '17:20', endTime: '18:05' },
    { number: 9, startTime: '19:30', endTime: '20:15' }, { number: 10, startTime: '20:25', endTime: '21:10' },
    { number: 11, startTime: '21:20', endTime: '22:05' }
  ];

  function slotFromText(number, text) {
    if (!text) return null;
    const times = String(text).match(/(\d{1,2}:\d{2})/g);
    if (!times || times.length < 2) return null;
    const norm = function (t) { const p = t.split(':'); return ('0' + p[0]).slice(-2) + ':' + p[1]; };
    return { number: number, startTime: norm(times[0]), endTime: norm(times[1]) };
  }

  async function fetchTimeSlots(base) {
    try {
      const raw = JSON.parse((await httpText(base + 'comm/gethours')).text);
      const arr = Array.isArray(raw) ? raw : (raw && Array.isArray(raw.rows) ? raw.rows : []);
      const map = new Map();
      for (let i = 0; i < arr.length; i++) {
        const it = arr[i]; if (!it) continue;
        const no = parseInt(it.nodeno, 10); if (!no) continue;
        const slot = slotFromText(no, it.memo) || slotFromText(no, it.nodename);
        if (slot) map.set(no, slot);
      }
      if (map.size >= 4) {
        const list = []; map.forEach(function (v) { list.push(v); });
        return list.sort(function (a, b) { return a.number - b.number; });
      }
    } catch (e) { log('作息接口失败：' + (e && e.message)); }
    return OFFICIAL_SLOTS;
  }

  // ---------- 主流程 ----------
  function waitPageReady(timeoutMs) {
    return new Promise(function (resolve) {
      const started = Date.now();
      const tick = function () {
        const ready = (typeof document === 'undefined') || !document.readyState || document.readyState === 'complete';
        if (ready || Date.now() - started > timeoutMs) { resolve(); return; }
        setTimeout(tick, 300);
      };
      tick();
    });
  }

  async function main() {
    log('启动（' + (AUTO ? '静默' : '手动') + '） url=' + location.href);
    // AUTO 模式下只有真正探测到教务会话后才提示自动导入（门户/CAS 页不弹）
    // 页面可能仍在加载（SPA 初始化），先等它就绪，避免误判"未登录"而触发跳转
    await waitPageReady(6000);

    log('入口判断：' + (isWebVpnPage() ? 'WebVPN 页面' : location.hostname));
    const resolved = await resolveBase();
    if (!resolved.base) {
      // 尚未进入教务系统：只给文字提示，由用户自己点（自动点击门户入口实测无效）
      if (AUTO) {
        log('未进入教务系统，静默模式仅提示不跳转');
        toast('请先进入教务系统：点「智慧校园」→「本科教学信息平台学生端」');
        return;
      }
      await report('还没有进入教务系统',
        '请手动依次点击进入教务系统，然后再点「执行导入」：\n\n' +
        '① 若当前是 WebVPN 页面，点「智慧校园」；\n' +
        '② 在智慧校园里点「本科教学信息平台学生端」；\n' +
        '③ 进入教务系统（出现左边栏/课表页）后回到本页点「执行导入」。\n\n' +
        '提示：如果还没登录，页面会先跳统一身份认证（学号+密码+验证码）。');
      return;
    }
    log('入口：' + resolved.base);
    if (AUTO) { toast('已识别到教务系统，正在自动导入课表…'); }

    // ② 教务学生端：若还没在课表页，先点"我的课表"，等加载遮罩消失
    if (!/for-std\/course-table/.test(location.pathname)) {
      if (clickCourseTableShortcut()) { await waitLoadingGone(6000); }
    }

    const html = await loadCourseTablePage(resolved.base);
    const semesters = parseSemesters(html);
    log('学期候选 ' + semesters.length + ' 个');
    const picked = await pickSemesterAndCourses(resolved.base, semesters);
    if (!picked.courses.length) {
      await report('没有解析到课程', '该学期可能没有排课，或学期 ID 不正确。入口：' + resolved.base);
      return;
    }

    // 作息：一律以官方 11 小节为准；先把课程节号映射到官方小节号
    let slots = OFFICIAL_SLOTS;
    let source = '官方标准（花江校区作息时间表 2025 版，11 小节）';
    try {
      const mapped = remapToOfficial(picked.activities, picked.courses);
      const derived = await fetchTimeSlots(resolved.base);
      if (!mapped && derived && derived.length) {
        slots = derived;
        source = '教务推导（未能与官方表对齐）';
      }
      await BP.savePresetTimeSlots(JSON.stringify(slots));
    } catch (e) { log('作息导入失败：' + (e && e.message)); }
    log('作息来源=' + source + '，' + slots.length + ' 节');
    if (source.indexOf('推导') >= 0) {
      await report('作息时间使用教务推导值',
        '本次未能与官方《桂林电子科技大学作息时间表（花江校区）》对齐，已改用教务系统推导的时间段（' + slots.length + ' 节）。\n' +
        '如显示异常，请在「设置 → GUET 教务账号 → 作息时间来源」切回“2025 官方标准”。');
    } else {
      toast('作息时间：' + source);
    }

    try {
      await BP.saveImportedCourses(JSON.stringify(picked.courses));
    } catch (e) {
      await report('课程保存失败', String(e && e.message));
      return;
    }

    // 学期开始日期 / 总周数 → 决定"当前周"
    try {
      const startDate = extractStartDate(html, picked.raw) || deriveStartDateFromWeekText(html);
      // 总周数 = 实际课程周次的最大值（修：原先初值写死 20，16 周的学期也会被写成 20）
      let maxWeek = 0;
      picked.courses.forEach(function (c) {
        (c.weeks || []).forEach(function (w) { if (w > maxWeek) maxWeek = w; });
      });
      const totalWeeks = Math.min(Math.max(maxWeek || 20, 1), 30);
      if (startDate) {
        await BP.saveCourseConfig(JSON.stringify({
          semesterStartDate: startDate,
          semesterTotalWeeks: totalWeeks,
          defaultClassDuration: 45,
          defaultBreakDuration: 10,
          firstDayOfWeek: 1
        }));
        log('已写入学年配置：start=' + startDate + ' weeks=' + totalWeeks);
      } else {
        log('未从教务页面解析到学期开始日期（当前周需手动设置一次）');
        if (!AUTO) toast('未能自动识别开学日期，请在课表设置里手动选一次');
      }
    } catch (e) { log('学年配置写入失败：' + (e && e.message)); }

    try {
      if (BP.saveSyncTarget) {
        await BP.saveSyncTarget({
          semesterId: String(picked.semester.id),
          baseUrl: resolved.base,
          adapterId: 'GUET',
          adapterName: '桂林电子科技大学'
        });
      }
    } catch (e) { log('登记同步目标失败：' + (e && e.message)); }

    if (!AUTO) { await maybeSaveCredential(); }

    try { sessionStorage.removeItem(NAV_KEY); } catch (e) { }
    toast('导入完成：' + picked.courses.length + ' 条课程（' + picked.semester.label + '）');
    try { B.notifyTaskCompletion(); } catch (e) { }
  }

  async function maybeSaveCredential() {
    try {
      if (!BP.saveGuetCredential) return;
      const consent = await BP.showAlert('可选：开启自动重登',
        '是否保存学号与密码？保存后教务会话过期时 App 会自动重新登录并刷新课表。\n' +
        '凭据使用系统 Keystore 加密，仅存本机；如不想保存，点「不用了」。', '保存');
      if (!consent) return;
      const u = await BP.showPrompt('保存登录凭据', '请输入学号：', '', 'validateGuetUsername');
      if (!u) return;
      const p = await BP.showPrompt('保存登录凭据', '请输入教务密码（仅存本机，Keystore 加密）：', '', 'validateGuetPassword');
      if (!p) return;
      await BP.saveGuetCredential(u, p, false);
      toast('已保存凭据：会话过期后将自动重登');
    } catch (e) { log('凭据保存失败（可忽略）：' + (e && e.message)); }
  }

  window.validateSemesterId = function (v) { return /^\d{3,}$/.test(v) ? false : '请输入纯数字的学期 ID'; };
  window.validateGuetUsername = function (v) { return String(v || '').trim().length >= 4 ? false : '请输入学号'; };
  window.validateGuetPassword = function (v) { return String(v || '').length >= 1 ? false : '请输入密码'; };

  main().catch(async function (e) {
    log('未捕获异常：' + (e && e.stack ? e.stack : e));
    try {
      if (AUTO) { toast('导入遇到问题，请手动点一次执行导入'); }
      else { await BP.showAlert('适配脚本异常', String((e && e.message) || e), '我知道了'); }
    } catch (_) { }
  });
})();
