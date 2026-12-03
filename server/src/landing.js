function esc(s) {
  return String(s == null ? "" : s).replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[c]);
}

/** Public page opened on the device: download the app and the activation steps. */
export function landingPage(rel, cfg, enroll) {
  cfg = cfg || {};
  const brand = esc(cfg.brand_name || "SMT MDM");
  const ver = rel ? `גרסה ${esc(rel.version_name)} · ${Math.round(rel.size / 1024 / 1024 * 10) / 10} MB` : "";
  const button = rel
    ? `<a class="dl" href="/mdm/app.apk">הורדת האפליקציה</a><div class="ver">${ver}</div>`
    : `<div class="dl off">האפליקציה עדיין בבנייה, נסה שוב בעוד כמה דקות</div>`;
  const enrollBox = enroll
    ? `<div class="card enroll"><div class="small">קוד סוכן להתקנה:</div><div class="code2">${esc(enroll)}</div><div class="small">הקלד אותו בשדה "קוד סוכן" במסך ההפעלה של האפליקציה.</div></div>`
    : "";
  const contact = cfg.contact_phone || cfg.contact_email
    ? `<p class="small">לעזרה: ${cfg.contact_phone ? `<a href="tel:${esc(cfg.contact_phone)}" dir="ltr">${esc(cfg.contact_phone)}</a>` : ""}${cfg.contact_phone && cfg.contact_email ? " · " : ""}${cfg.contact_email ? `<a href="mailto:${esc(cfg.contact_email)}">${esc(cfg.contact_email)}</a>` : ""}</p>`
    : "";
  return `<!doctype html>
<html lang="he" dir="rtl">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>${brand}</title>
<style>
:root{--bg:#f3f5f8;--card:#fff;--text:#1b1f24;--muted:#5d6876;--line:#e1e6ed;--blue:#1f4e79}
@media (prefers-color-scheme:dark){:root{--bg:#12161c;--card:#1b2129;--text:#e8ecf1;--muted:#9aa6b4;--line:#2c3540;--blue:#7fb2e5}}
*{box-sizing:border-box}
body{margin:0;background:var(--bg);color:var(--text);font:17px/1.6 system-ui,-apple-system,"Segoe UI",Arial,sans-serif}
main{max-width:720px;margin:0 auto;padding:24px 16px}
.brand{display:flex;align-items:center;gap:12px;margin-bottom:4px}
.brand img{width:52px;height:52px;border-radius:12px}
h1{color:var(--blue);margin:0;font-size:28px}
.sub{color:var(--muted);margin:0 0 20px;font-size:14px}
.card{background:var(--card);border:1px solid var(--line);border-radius:14px;padding:18px 20px;margin-bottom:14px}
.dl{display:block;text-align:center;background:var(--blue);color:#fff;text-decoration:none;font-size:22px;font-weight:600;padding:18px;border-radius:12px}
@media (prefers-color-scheme:dark){.dl{color:#0d1117}}
.dl.off{background:var(--line);color:var(--muted)}
.ver{text-align:center;color:var(--muted);font-size:14px;margin-top:8px}
.enroll{text-align:center}
.code2{font-family:ui-monospace,Consolas,monospace;font-size:30px;font-weight:800;letter-spacing:4px;color:var(--blue);margin:6px 0}
ol{margin:0;padding-inline-start:22px}
li{margin-bottom:12px}
b{font-weight:600}
.code{font-family:ui-monospace,Consolas,monospace;direction:ltr;unicode-bidi:embed;background:var(--bg);padding:1px 6px;border-radius:5px}
a{color:var(--blue)}
.small{color:var(--muted);font-size:14px}
</style>
</head>
<body>
<main>
<div class="brand"><img src="/mdm/logo.png" alt="" onerror="this.style.display='none'"><div><h1>${brand}</h1><div class="sub">${esc(cfg.brand_dev || "ניהול וחסימה של המכשיר מרחוק")}</div></div></div>
<div class="card">${button}</div>
${enrollBox}
<div class="card">
<h2 style="margin-top:0;font-size:20px">איך מפעילים</h2>
<ol>
<li>מורידים ומתקינים את האפליקציה. אם מופיעה בקשה לאשר התקנה ממקור לא ידוע, מאשרים.</li>
<li>מחברים את המכשיר ל-<b>Wi-Fi</b>. גם נקודה חמה מהטלפון בלי אינטרנט מספיקה.</li>
<li>מפעילים <b>אפשרויות מפתחים</b>. ב-ZETA: הגדרות ← הגדרות מפעל ← הגדרות מפתח, והקוד הוא <span class="code">7890</span> ואחריו השעה הנוכחית (בשעה 21 הקוד הוא <span class="code">789021</span>).</li>
<li>פותחים את האפליקציה, נותנים שם למכשיר${enroll ? " ומקלידים את קוד הסוכן שלמעלה" : ""}, ולוחצים <b>התחל</b>.</li>
<li>בהגדרות שנפתחות מדליקים <b>ניפוי באגים אלחוטי</b>, נכנסים אליו ולוחצים <b>התאמת מכשיר באמצעות קוד</b>.</li>
<li>מקלידים את הקוד בן 6 הספרות בהתראה של ${brand} (מושכים את שורת ההתראות למטה).</li>
<li>כשכתוב "ההפעלה הצליחה", המכשיר ממתין לאישור בממשק הניהול.</li>
</ol>
<p class="small">את החשבונות (גוגל וכו') לא צריך למחוק: האפליקציה משביתה לרגע את האפליקציות שמחזיקות אותם, ומחזירה אותן מיד אחרי ההפעלה. אם יש במכשיר משתמש נוסף או פרופיל אורח, צריך למחוק אותם.</p>
<p class="small">המערכת עובדת גם במכשירים עם סינון (נטפרי וכדומה).</p>
</div>
${contact}
<p class="small"><a href="/mdm/rootcheck.apk">הורדת אפליקציית בדיקת רוט</a> · <a href="/mdm/admin">ממשק הניהול</a></p>
</main>
</body>
</html>`;
}
