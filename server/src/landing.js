export function landingPage(rel) {
  return `<!doctype html><html lang="he" dir="rtl"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>SMT MDM</title></head>
<body style="font-family:system-ui;padding:24px"><h1>SMT MDM</h1><p>${rel ? "גרסה " + rel.version_name : "עדיין אין גרסה"}</p></body></html>`;
}
