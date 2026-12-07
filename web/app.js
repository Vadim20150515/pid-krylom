/* Під Крилом — кабінет батьків (сайт і режим батьків у додатку) */
(function () {
  "use strict";

  var CFG = window.PK_CONFIG || {};
  var params = new URLSearchParams(location.search);
  var IN_APP = params.get("app") === "1";
  var root = document.getElementById("root");
  var who = document.getElementById("who");
  var modalEl = document.getElementById("modal");
  var toastEl = document.getElementById("toast");

  if (IN_APP) document.getElementById("logo").removeAttribute("href");

  if (!CFG.SUPABASE_URL || CFG.SUPABASE_URL.indexOf("PASTE") === 0 || !window.supabase) {
    root.innerHTML = '<div class="wrap" style="padding-top:40px"><div class="warn">Сайт ще не під\'єднано до бази даних (немає налаштувань Supabase у config.js) або немає інтернету.</div></div>';
    return;
  }

  var sb = window.supabase.createClient(CFG.SUPABASE_URL, CFG.SUPABASE_ANON_KEY, {
    auth: { persistSession: true, autoRefreshToken: true, detectSessionInUrl: true }
  });

  // ---------- Стан ----------
  var S = {
    user: null, profile: null, children: [], cur: null, tab: "overview",
    apps: [], sites: [], events: [],
    authMode: params.get("mode") === "reg" ? "reg" : "login",
    regName: params.get("name") || "", regRole: params.get("role") === "mom" ? "mom" : "dad",
    authMsg: "", add: null, confirmDelete: false, busy: false
  };

  // ---------- Допоміжні ----------
  function esc(s) {
    return String(s == null ? "" : s).replace(/[&<>"']/g, function (c) {
      return { "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c];
    });
  }
  var toastTimer;
  function toast(msg) {
    toastEl.innerHTML = '<div class="toast" role="status">' + esc(msg) + "</div>";
    clearTimeout(toastTimer);
    toastTimer = setTimeout(function () { toastEl.innerHTML = ""; }, 3200);
  }
  function fmtMin(m) {
    if (m == null) return "без ліміту";
    m = Math.round(m);
    if (m < 60) return m + " хв";
    return Math.floor(m / 60) + " год" + (m % 60 ? " " + (m % 60) + " хв" : "");
  }
  function ago(ts) {
    if (!ts) return "ще не виходив на зв'язок";
    var s = (Date.now() - new Date(ts).getTime()) / 1000;
    if (s < 120) return "на зв'язку";
    if (s < 3600) return "був на зв'язку " + Math.round(s / 60) + " хв тому";
    if (s < 86400) return "був на зв'язку " + Math.round(s / 3600) + " год тому";
    return "був на зв'язку " + new Date(ts).toLocaleDateString("uk-UA");
  }
  function genPass() {
    var words = ["Sova", "Krylo", "Zirka", "Lis", "Mist", "Hora", "Sonce", "Richka"];
    return words[Math.floor(Math.random() * words.length)] + "-" + (1000 + Math.floor(Math.random() * 9000));
  }
  function translit(s) {
    var m = { а:"a",б:"b",в:"v",г:"h",ґ:"g",д:"d",е:"e",є:"ie",ж:"zh",з:"z",и:"y",і:"i",ї:"i",й:"i",к:"k",л:"l",м:"m",н:"n",о:"o",п:"p",р:"r",с:"s",т:"t",у:"u",ф:"f",х:"kh",ц:"ts",ч:"ch",ш:"sh",щ:"shch",ь:"",ю:"iu",я:"ia","'":"","’":"" };
    return String(s).toLowerCase().split("").map(function (c) { return m[c] != null ? m[c] : c; }).join("").replace(/[^a-z0-9]/g, "") || "dytyna";
  }
  function cleanDomain(s) {
    s = String(s || "").trim().toLowerCase();
    s = s.replace(/^[a-z]+:\/\//, "").replace(/^www\./, "");
    s = s.split(/[\/?#:]/)[0];
    return /^[a-z0-9.-]+\.[a-z]{2,}$/.test(s) ? s : "";
  }
  function curChild() {
    for (var i = 0; i < S.children.length; i++) if (S.children[i].id === S.cur) return S.children[i];
    return null;
  }
  function fail(err) {
    console.error(err);
    toast("Помилка: " + (err && err.message ? err.message : "немає зв'язку"));
  }

  // ---------- Завантаження даних ----------
  async function loadAll() {
    var p = await sb.from("profiles").select("*").eq("id", S.user.id).maybeSingle();
    if (p.error) return fail(p.error);
    S.profile = p.data || { name: "", role: "dad" };
    var c = await sb.from("children").select("*").order("created_at");
    if (c.error) return fail(c.error);
    S.children = c.data || [];
    if (!curChild()) S.cur = S.children.length ? S.children[0].id : null;
    await loadChild();
    render();
  }

  async function loadChild() {
    if (!S.cur) { S.apps = []; S.sites = []; S.events = []; return; }
    var res = await Promise.all([
      sb.from("child_apps").select("*").eq("child_id", S.cur).order("used_today_min", { ascending: false }),
      sb.from("blocked_sites").select("*").eq("child_id", S.cur).order("created_at", { ascending: false }),
      sb.from("events").select("*").eq("child_id", S.cur).order("created_at", { ascending: false }).limit(8)
    ]);
    S.apps = res[0].data || [];
    S.sites = res[1].data || [];
    S.events = res[2].data || [];
  }

  async function refresh() {
    if (!S.user || S.add) return;
    var a = document.activeElement;
    if (a && /INPUT|SELECT|TEXTAREA/.test(a.tagName)) return;
    var c = await sb.from("children").select("*").order("created_at");
    if (!c.error) S.children = c.data || [];
    await loadChild();
    render();
  }
  setInterval(refresh, 15000);

  // ---------- Вхід і реєстрація ----------
  function renderAuth() {
    who.innerHTML = IN_APP ? "" : '<a class="btn" href="./">На головну</a>';
    var reg = S.authMode === "reg";
    var h = '<main style="padding:48px 20px;display:flex;justify-content:center">' +
      '<form class="card stack" id="auth-form" style="width:100%;max-width:440px;padding:32px">' +
      '<div class="seg"><button type="button" data-act="auth-login" class="' + (reg ? "" : "on") + '">Вхід</button>' +
      '<button type="button" data-act="auth-reg" class="' + (reg ? "on" : "") + '">Реєстрація</button></div>' +
      "<h1 style=\"font-size:26px;font-weight:800\">" + (reg ? "Реєстрація батьків" : "Вхід для батьків") + "</h1>";
    if (reg) {
      h += '<p class="muted" style="margin:0;font-size:14px">Реєстрація лише для батьків. Акаунт дитини ви створите після того, як введете код з її телефону.</p>' +
        '<div><label for="r-name">Ваше ім\'я</label><input class="field" id="r-name" required maxlength="40" value="' + esc(S.regName) + '" placeholder="Олег"></div>' +
        '<div><label>Хто ви для дитини</label><div style="display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:8px">' +
        '<button type="button" class="btn ' + (S.regRole === "dad" ? "on" : "") + '" data-act="role-dad" aria-pressed="' + (S.regRole === "dad") + '">Тато</button>' +
        '<button type="button" class="btn ' + (S.regRole === "mom" ? "on" : "") + '" data-act="role-mom" aria-pressed="' + (S.regRole === "mom") + '">Мама</button></div></div>';
    }
    h += '<div><label for="a-email">Email</label><input class="field" id="a-email" type="email" required autocomplete="email" placeholder="you@gmail.com"></div>' +
      '<div><label for="a-pass">Пароль</label><input class="field" id="a-pass" type="password" required minlength="8" autocomplete="' + (reg ? "new-password" : "current-password") + '" placeholder="Мінімум 8 символів"></div>' +
      '<button class="btn primary big" type="submit"' + (S.busy ? " disabled" : "") + ">" + (reg ? "Зареєструватися" : "Увійти") + "</button>";
    if (!reg) h += '<button type="button" class="btn small" style="align-self:flex-start;border:none;padding:0" data-act="forgot">Забули пароль?</button>';
    if (S.authMsg) h += '<div class="warn">' + esc(S.authMsg) + "</div>";
    if (IN_APP) h += '<button type="button" class="btn small" style="border:none" data-act="child-phone">Це телефон дитини? Повернутися до Бубо</button>';
    h += "</form></main>";
    root.innerHTML = h;
  }

  async function submitAuth() {
    var email = document.getElementById("a-email").value.trim();
    var pass = document.getElementById("a-pass").value;
    S.busy = true; S.authMsg = "";
    try {
      if (S.authMode === "reg") {
        S.regName = document.getElementById("r-name").value.trim();
        var r = await sb.auth.signUp({
          email: email, password: pass,
          options: {
            data: { name: S.regName, role: S.regRole },
            emailRedirectTo: IN_APP ? undefined : location.origin + location.pathname
          }
        });
        if (r.error) throw r.error;
        if (!r.data.session) {
          S.authMsg = "Майже готово! Ми надіслали лист на " + email + ". Натисніть посилання в ньому, а потім увійдіть.";
          S.authMode = "login";
        }
      } else {
        var l = await sb.auth.signInWithPassword({ email: email, password: pass });
        if (l.error) throw l.error;
      }
    } catch (e) {
      var m = e.message || "";
      if (/Invalid login/i.test(m)) m = "Неправильний email або пароль.";
      else if (/already registered/i.test(m)) m = "Цей email вже зареєстровано. Увійдіть.";
      else if (/Email not confirmed/i.test(m)) m = "Підтвердіть email: відкрийте лист, який ми надіслали.";
      else if (/at least/i.test(m)) m = "Пароль закороткий: мінімум 8 символів.";
      S.authMsg = m || "Не вдалося. Перевірте інтернет.";
    }
    S.busy = false;
    if (!S.user) renderAuth();
  }

  // ---------- Кабінет ----------
  function render() {
    if (!S.user) return renderAuth();
    var roleLabel = S.profile && S.profile.role === "mom" ? "Мама" : "Тато";
    who.innerHTML = '<span class="muted" style="font-size:15px">' + esc(roleLabel + " " + ((S.profile && S.profile.name) || "")) + '</span><button class="btn small" data-act="logout">Вийти</button>';

    var k = curChild();
    var h = '<main class="wrap" style="padding-top:28px;padding-bottom:56px;display:flex;flex-wrap:wrap;gap:24px;align-items:flex-start">';
    // Бокове меню
    h += '<aside class="side"><div class="card" style="padding:14px;display:flex;flex-direction:column;gap:6px"><div class="muted" style="font-size:13px;font-weight:700;padding:4px 8px">ДІТИ</div>';
    S.children.forEach(function (c) {
      h += '<button class="kid ' + (c.id === S.cur ? "on" : "") + '" data-act="pick-kid" data-id="' + c.id + '"><b style="font-size:15px">' + esc(c.name) + '</b><div class="muted" style="font-size:13px">' + esc(c.device_model || "Android") + "</div></button>";
    });
    h += '<button class="btn small" style="margin-top:4px;border-style:dashed" data-act="add-start">+ Додати дитину</button></div>';
    if (k) {
      var tabs = [["overview", "Огляд"], ["apps", "Додатки"], ["limits", "Ліміти часу"], ["sites", "Сайти"], ["account", "Акаунт дитини"]];
      h += '<nav class="card nav" style="padding:8px">' + tabs.map(function (t) {
        return '<button class="' + (S.tab === t[0] ? "on" : "") + '" data-act="tab" data-tab="' + t[0] + '">' + t[1] + "</button>";
      }).join("") + "</nav>";
    }
    h += "</aside><section class=\"content\">";

    if (!k) {
      h += '<div class="card stack" style="align-items:flex-start"><img src="bubo.svg" alt="" width="72" height="72"><h1 style="font-size:26px;font-weight:800">Додайте першу дитину</h1>' +
        '<p class="muted" style="margin:0">Встановіть «Під Крилом» на Android-телефон дитини, оберіть «Я дитина», і Бубо покаже код. Введіть його тут.</p>' +
        '<div class="row"><button class="btn primary" data-act="add-start">Ввести код</button>' + (IN_APP ? "" : '<a class="btn" href="' + esc(CFG.APK_URL) + '">Завантажити APK</a>') + "</div></div>";
    } else {
      var online = k.last_seen && (Date.now() - new Date(k.last_seen).getTime()) < 120000;
      h += '<div style="display:flex;flex-wrap:wrap;justify-content:space-between;align-items:center;gap:12px"><div>' +
        '<h1 style="font-size:30px;font-weight:800">' + esc(k.name) + "</h1>" +
        '<div class="row" style="gap:8px;margin-top:6px"><span class="muted" style="font-size:15px">' + esc(k.device_model || "Android") + " · " + ago(k.last_seen) + "</span>" +
        (k.locked ? '<span class="pill red">Телефон заблоковано</span>' : "") +
        (k.last_seen && !k.protection_ok ? '<span class="pill red">Захист не налаштовано</span>' : (online ? '<span class="pill green">Захист працює</span>' : "")) +
        "</div></div>" +
        (k.locked ? '<button class="btn ok big" data-act="lock">Розблокувати телефон</button>' : '<button class="btn danger big" data-act="lock">Заблокувати телефон</button>') +
        "</div>";
      h += renderTab(k);
    }
    h += "</section></main>";
    root.innerHTML = h;
    renderModal();
  }

  function renderTab(k) {
    var h = "";
    if (S.tab === "overview") {
      var blocked = S.apps.filter(function (a) { return a.blocked; }).length;
      h += '<div class="row" style="align-items:stretch">' +
        '<div class="card stat"><span class="muted" style="font-size:14px">Сьогодні в телефоні</span><b>' + fmtMin(k.usage_today_min) + '</b><span class="muted" style="font-size:14px">ліміт: ' + fmtMin(k.daily_limit_min) + "</span></div>" +
        '<div class="card stat"><span class="muted" style="font-size:14px">Заблоковано додатків</span><b>' + blocked + "</b></div>" +
        '<div class="card stat"><span class="muted" style="font-size:14px">Заборонених сайтів</span><b>' + S.sites.length + "</b></div></div>";
      h += '<div class="card"><h3 style="font-size:17px;margin-bottom:8px">Найбільше часу сьогодні</h3>';
      var top = S.apps.filter(function (a) { return a.used_today_min > 0; }).slice(0, 6);
      if (!top.length) h += '<p class="muted" style="margin:0">Даних ще немає. Вони з\'являться, коли на телефоні дитини увімкнуть захист.</p>';
      top.forEach(function (a) {
        h += '<div class="list-row" style="justify-content:space-between;padding:10px 0"><b style="font-weight:600">' + esc(a.label) + '</b><span class="muted">' + fmtMin(a.used_today_min) + "</span></div>";
      });
      h += "</div>";
      if (S.events.length) {
        h += '<div class="card"><h3 style="font-size:17px;margin-bottom:8px">Події</h3>' + S.events.map(function (e) {
          return '<div class="list-row" style="padding:10px 0;justify-content:space-between"><span>' + esc(e.message) + '</span><span class="muted" style="font-size:14px">' + new Date(e.created_at).toLocaleString("uk-UA") + "</span></div>";
        }).join("") + "</div>";
      }
    }
    if (S.tab === "apps") {
      h += '<div class="card" style="padding:8px 20px">';
      if (!S.apps.length) h += '<p class="muted">Список додатків з\'явиться за хвилину після того, як на телефоні дитини увімкнуть захист.</p>';
      var opts = [["", "Без ліміту"], ["15", "15 хв"], ["30", "30 хв"], ["60", "1 год"], ["120", "2 год"]];
      S.apps.forEach(function (a) {
        h += '<div class="list-row"><div style="flex:1 1 180px;min-width:0"><b>' + esc(a.label) + '</b><div class="muted" style="font-size:13px">сьогодні ' + fmtMin(a.used_today_min) + "</div></div>" +
          '<label style="display:flex;align-items:center;gap:8px;margin:0;font-weight:500" class="muted">Ліміт <select class="field" style="height:38px;width:auto" data-change="app-limit" data-pkg="' + esc(a.package) + '">' +
          opts.map(function (o) { return '<option value="' + o[0] + '"' + (String(a.limit_min || "") === o[0] ? " selected" : "") + ">" + o[1] + "</option>"; }).join("") +
          "</select></label>" +
          (a.blocked
            ? '<button class="btn small blocked" style="min-width:140px" aria-pressed="true" data-act="app-block" data-pkg="' + esc(a.package) + '">Заблоковано</button>'
            : '<button class="btn small" style="min-width:140px" aria-pressed="false" data-act="app-block" data-pkg="' + esc(a.package) + '">Заблокувати</button>') +
          "</div>";
      });
      h += "</div>";
    }
    if (S.tab === "limits") {
      var dl = [[60, "1 год"], [120, "2 год"], [180, "3 год"], [240, "4 год"], [null, "Без ліміту"]];
      h += '<div class="card stack"><div><h3 style="font-size:17px">Загальний ліміт на день</h3><p class="muted" style="margin:4px 0 0;font-size:14px">Коли час вийде, усі додатки закриються до завтра. Дзвінки працюватимуть.</p></div><div class="row" style="gap:8px">' +
        dl.map(function (o) {
          var on = (k.daily_limit_min || null) === o[0];
          return '<button class="btn ' + (on ? "on" : "") + '" aria-pressed="' + on + '" data-act="daily" data-v="' + (o[0] || "") + '">' + o[1] + "</button>";
        }).join("") + "</div></div>";
      h += '<div class="card stack"><div style="display:flex;flex-wrap:wrap;justify-content:space-between;align-items:center;gap:12px"><div><h3 style="font-size:17px">Нічний режим</h3><p class="muted" style="margin:4px 0 0;font-size:14px">У цей час телефон заблоковано.</p></div>' +
        (k.night_enabled ? '<button class="btn primary" aria-pressed="true" data-act="night">Увімкнено</button>' : '<button class="btn" aria-pressed="false" data-act="night">Вимкнено</button>') + "</div>" +
        '<div class="row"><div><label for="n-start">З</label><input class="field" type="time" id="n-start" data-change="night-time" value="' + esc((k.night_start || "21:00").slice(0, 5)) + '" style="width:140px"></div>' +
        '<div><label for="n-end">До</label><input class="field" type="time" id="n-end" data-change="night-time" value="' + esc((k.night_end || "07:00").slice(0, 5)) + '" style="width:140px"></div></div></div>';
    }
    if (S.tab === "sites") {
      h += '<div class="card stack"><h3 style="font-size:17px">Заборонені сайти</h3>' +
        '<form class="row" id="site-form" style="gap:10px"><label for="site-in" style="position:absolute;width:1px;height:1px;overflow:hidden;clip:rect(0 0 0 0)">Адреса сайту</label>' +
        '<input class="field" id="site-in" placeholder="наприклад, tiktok.com" style="flex:1 1 240px;width:auto"><button class="btn primary" type="submit">Заборонити</button></form>' +
        '<p class="muted" style="margin:0;font-size:14px">Працює в Chrome, Samsung Internet, Firefox, Opera, Edge та інших популярних браузерах.</p>';
      S.sites.forEach(function (s) {
        h += '<div class="list-row" style="justify-content:space-between;padding:10px 0"><b style="font-weight:600">' + esc(s.domain) + '</b><button class="btn small" data-act="site-del" data-domain="' + esc(s.domain) + '">Дозволити</button></div>';
      });
      h += "</div>";
    }
    if (S.tab === "account") {
      h += '<form class="card stack" id="cred-form"><h3 style="font-size:17px">Дані для входу дитини</h3>' +
        '<p class="muted" style="margin:0;font-size:14px">З цими даними ' + esc(k.name) + ' може увійти в «Під Крилом» на новому телефоні («У мене вже є акаунт дитини»). Змінити пароль можете лише ви.</p>' +
        '<div><label for="c-email">Email дитини</label><input class="field" id="c-email" type="email" required value="' + esc(k.login_email || (translit(k.name) + "." + (1000 + Math.floor(Math.random() * 9000)) + "@pidkrylom.app")) + '"></div>' +
        '<div><label for="c-pass">' + (k.login_email ? "Новий пароль" : "Пароль") + '</label><div class="row" style="gap:8px;flex-wrap:nowrap"><input class="field mono" id="c-pass" required minlength="6" value="' + esc(genPass()) + '" style="flex:1 1 auto;min-width:0"><button type="button" class="btn" data-act="gen-pass">Придумати</button></div></div>' +
        '<button class="btn primary" type="submit" style="align-self:flex-start">' + (k.login_email ? "Змінити пароль" : "Створити акаунт дитини") + "</button>" +
        (k.login_email ? '<p class="muted" style="margin:0;font-size:14px">Зараз дитина входить як <b>' + esc(k.login_email) + "</b>. Старий пароль показати неможливо: він зберігається зашифрованим.</p>" : "") +
        "</form>";
      h += '<div class="card stack"><h3 style="font-size:17px">Від\'єднати телефон</h3><p class="muted" style="margin:0;font-size:14px">Захист на телефоні вимкнеться, а всі правила й дані цієї дитини буде видалено. Після цього «Під Крилом» можна видалити з телефону.</p>' +
        (S.confirmDelete
          ? '<div class="row"><button class="btn danger" data-act="del-kid">Так, видалити ' + esc(k.name) + '</button><button class="btn" data-act="del-cancel">Скасувати</button></div>'
          : '<button class="btn" style="align-self:flex-start" data-act="del-ask">Видалити дитину</button>') + "</div>";
    }
    return h;
  }

  // ---------- Додавання дитини ----------
  function renderModal() {
    var a = S.add;
    if (!a) { modalEl.innerHTML = ""; return; }
    var h = '<div class="modal-bg"><div class="modal stack" role="dialog" aria-label="Додати дитину">';
    if (a.step === 1) {
      h += '<div class="muted" style="font-size:13px;font-weight:700">КРОК 1 З 2</div><h2 style="font-size:22px;font-weight:800">Введіть код з телефону дитини</h2>' +
        '<form class="stack" id="code-form"><div><label for="k-code">Код</label><input class="field code-in" id="k-code" inputmode="numeric" autocomplete="one-time-code" maxlength="7" required placeholder="482 917"></div>' +
        '<button class="btn primary big" type="submit"' + (S.busy ? " disabled" : "") + ">Під'єднати</button></form>";
    } else if (a.step === 2) {
      h += '<div style="font-size:13px;font-weight:700;color:#1E7B4F">' + esc(a.name) + ' ПІД\'ЄДНАНО · КРОК 2 З 2</div><h2 style="font-size:22px;font-weight:800">Створіть акаунт дитини</h2>' +
        '<p class="muted" style="margin:0;font-size:14px">З цими даними дитина зможе увійти на новому телефоні. Email не обов\'язково має бути справжнім.</p>' +
        '<form class="stack" id="kid-cred-form"><div><label for="n-email">Email дитини</label><input class="field" id="n-email" type="email" required value="' + esc(a.email) + '"></div>' +
        '<div><label for="n-pass">Пароль дитини</label><div class="row" style="gap:8px;flex-wrap:nowrap"><input class="field mono" id="n-pass" required minlength="6" value="' + esc(a.pass) + '" style="flex:1 1 auto;min-width:0"><button type="button" class="btn" data-act="gen-pass-new">Придумати</button></div></div>' +
        '<button class="btn primary big" type="submit"' + (S.busy ? " disabled" : "") + ">Створити акаунт</button></form>";
    } else {
      h += '<img src="bubo.svg" alt="" width="64" height="64"><h2 style="font-size:22px;font-weight:800">Готово!</h2>' +
        '<p style="margin:0">Запишіть дані для входу ' + esc(a.name) + ':</p><div class="card mono" style="padding:14px">' + esc(a.email) + "<br>" + esc(a.pass) + "</div>" +
        '<p class="muted" style="margin:0;font-size:14px">Тепер на телефоні дитини Бубо попросить увімкнути три дозволи. Допоможіть їй це зробити.</p>' +
        '<button class="btn primary" data-act="add-close">Добре</button>';
    }
    if (a.step !== 3) h += '<button class="btn" style="border:none" data-act="add-close">' + (a.step === 2 ? "Пізніше" : "Скасувати") + "</button>";
    h += "</div></div>";
    modalEl.innerHTML = h;
    var f = modalEl.querySelector("input");
    if (f && a.step === 1) f.focus();
  }

  // ---------- Дії ----------
  async function updateChild(fields) {
    var r = await sb.from("children").update(fields).eq("id", S.cur);
    if (r.error) return fail(r.error);
    var k = curChild();
    Object.keys(fields).forEach(function (key) { k[key] = fields[key]; });
    render();
  }

  async function onClick(e) {
    var el = e.target.closest("[data-act]");
    if (!el) return;
    var act = el.getAttribute("data-act");
    var k = curChild();
    try {
      switch (act) {
        case "auth-login": S.authMode = "login"; S.authMsg = ""; renderAuth(); break;
        case "auth-reg": S.authMode = "reg"; S.authMsg = ""; renderAuth(); break;
        case "role-dad": S.regName = document.getElementById("r-name").value; S.regRole = "dad"; renderAuth(); break;
        case "role-mom": S.regName = document.getElementById("r-name").value; S.regRole = "mom"; renderAuth(); break;
        case "forgot": {
          var em = document.getElementById("a-email").value.trim();
          if (!em) { S.authMsg = "Введіть email, і ми надішлемо посилання для нового пароля."; renderAuth(); break; }
          var fr = await sb.auth.resetPasswordForEmail(em, { redirectTo: IN_APP ? undefined : location.origin + location.pathname });
          S.authMsg = fr.error ? fr.error.message : "Лист для зміни пароля надіслано на " + em + ".";
          renderAuth(); break;
        }
        case "child-phone": if (window.PkApp) window.PkApp.resetRole(); break;
        case "logout": await sb.auth.signOut(); break;
        case "pick-kid": S.cur = el.getAttribute("data-id"); S.tab = "overview"; S.confirmDelete = false; await loadChild(); render(); break;
        case "tab": S.tab = el.getAttribute("data-tab"); S.confirmDelete = false; render(); break;
        case "lock":
          await updateChild({ locked: !k.locked });
          toast(k.locked ? "Телефон " + k.name + " заблоковано. Спрацює за кілька секунд." : "Телефон " + k.name + " розблоковано.");
          break;
        case "daily": {
          var v = el.getAttribute("data-v");
          await updateChild({ daily_limit_min: v ? parseInt(v, 10) : null });
          break;
        }
        case "night": await updateChild({ night_enabled: !k.night_enabled }); break;
        case "app-block": {
          var pkg = el.getAttribute("data-pkg");
          var app = S.apps.find(function (x) { return x.package === pkg; });
          var r = await sb.from("child_apps").update({ blocked: !app.blocked }).eq("child_id", S.cur).eq("package", pkg);
          if (r.error) return fail(r.error);
          app.blocked = !app.blocked;
          toast(app.label + (app.blocked ? " заблоковано" : " дозволено"));
          render(); break;
        }
        case "site-del": {
          var d = el.getAttribute("data-domain");
          var sd = await sb.from("blocked_sites").delete().eq("child_id", S.cur).eq("domain", d);
          if (sd.error) return fail(sd.error);
          S.sites = S.sites.filter(function (s) { return s.domain !== d; });
          render(); break;
        }
        case "gen-pass": document.getElementById("c-pass").value = genPass(); break;
        case "gen-pass-new": S.add.pass = genPass(); document.getElementById("n-pass").value = S.add.pass; break;
        case "del-ask": S.confirmDelete = true; render(); break;
        case "del-cancel": S.confirmDelete = false; render(); break;
        case "del-kid": {
          var dk = await sb.from("children").delete().eq("id", S.cur);
          if (dk.error) return fail(dk.error);
          toast(k.name + " видалено");
          S.cur = null; S.confirmDelete = false; S.tab = "overview";
          await loadAll(); break;
        }
        case "add-start": S.add = { step: 1 }; renderModal(); break;
        case "add-close": S.add = null; renderModal(); await loadAll(); break;
      }
    } catch (err) { fail(err); }
  }

  async function onChange(e) {
    var el = e.target.closest("[data-change]");
    if (!el) return;
    var kind = el.getAttribute("data-change");
    try {
      if (kind === "app-limit") {
        var pkg = el.getAttribute("data-pkg");
        var v = el.value ? parseInt(el.value, 10) : null;
        var r = await sb.from("child_apps").update({ limit_min: v }).eq("child_id", S.cur).eq("package", pkg);
        if (r.error) return fail(r.error);
        var app = S.apps.find(function (x) { return x.package === pkg; });
        app.limit_min = v;
        toast("Ліміт для " + app.label + ": " + fmtMin(v));
      }
      if (kind === "night-time") {
        var s = document.getElementById("n-start").value, en = document.getElementById("n-end").value;
        if (s && en) { await updateChild({ night_start: s, night_end: en }); toast("Нічний режим: " + s + " – " + en); }
      }
    } catch (err) { fail(err); }
  }

  async function onSubmit(e) {
    var f = e.target;
    if (!f.id) return;
    e.preventDefault();
    try {
      if (f.id === "auth-form") return submitAuth();
      if (f.id === "site-form") {
        var input = document.getElementById("site-in");
        var d = cleanDomain(input.value);
        if (!d) { toast("Введіть адресу сайту, наприклад tiktok.com"); return; }
        var r = await sb.from("blocked_sites").upsert({ child_id: S.cur, domain: d });
        if (r.error) return fail(r.error);
        toast(d + " заборонено");
        await loadChild(); render(); return;
      }
      if (f.id === "code-form") {
        var code = document.getElementById("k-code").value.replace(/\D/g, "");
        if (code.length !== 6) { toast("Код має 6 цифр"); return; }
        S.busy = true; renderModal();
        var c = await sb.rpc("parent_claim", { p_code: code });
        S.busy = false;
        if (c.error) { renderModal(); return fail(c.error); }
        if (c.data && c.data.error) { renderModal(); toast("Неправильний код. Перевірте цифри на телефоні дитини."); return; }
        S.cur = c.data.child_id;
        S.add = { step: 2, childId: c.data.child_id, name: c.data.name,
          email: translit(c.data.name) + "." + (1000 + Math.floor(Math.random() * 9000)) + "@pidkrylom.app", pass: genPass() };
        renderModal(); return;
      }
      if (f.id === "kid-cred-form" || f.id === "cred-form") {
        var isNew = f.id === "kid-cred-form";
        var email = document.getElementById(isNew ? "n-email" : "c-email").value.trim();
        var pass = document.getElementById(isNew ? "n-pass" : "c-pass").value.trim();
        var childId = isNew ? S.add.childId : S.cur;
        S.busy = true;
        var s = await sb.rpc("parent_set_child_login", { p_child: childId, p_email: email, p_password: pass });
        S.busy = false;
        if (s.error) return fail(s.error);
        if (s.data && s.data.error) {
          toast(s.data.error === "email_taken" ? "Цей email вже використовується. Придумайте інший." : "Пароль має бути не коротший за 6 символів.");
          return;
        }
        if (isNew) { S.add.step = 3; S.add.email = email; S.add.pass = pass; renderModal(); }
        else { toast("Збережено. Новий пароль: " + pass); await loadAll(); }
      }
    } catch (err) { S.busy = false; fail(err); }
  }

  document.addEventListener("click", onClick);
  document.addEventListener("change", onChange);
  document.addEventListener("submit", onSubmit);

  // ---------- Старт ----------
  sb.auth.onAuthStateChange(function (event, session) {
    var u = session ? session.user : null;
    if (u && (!S.user || S.user.id !== u.id)) { S.user = u; setTimeout(loadAll, 0); }
    else if (!u && S.user) { S.user = null; S.children = []; S.cur = null; renderAuth(); }
    else if (!u && !S.user) { renderAuth(); }
  });
})();
