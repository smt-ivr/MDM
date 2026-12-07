// Small helpers shared by the device sub-pages (per-app protection, firewall membership).

/** The three per-app protections, matching the server's policy lists. */
export const PROT = [
  ['no_uninstall_apps', 'חסימת הסרה', 'אי אפשר להסיר את האפליקציה'],
  ['no_control_apps', 'חסימת עצירה וניקוי נתונים', 'אנדרואיד 11+ (השתיים נחסמות יחד)'],
  ['no_disable_apps', 'חסימת השבתה', 'אם משביתים אותה, היא מופעלת מחדש מיד'],
];

/** True if `pkg` has protection `key` (honouring the legacy combined protect_apps list). */
export const protOf = (policy, pkg, key) =>
  (policy[key] || []).includes(pkg) || (policy.protect_apps || []).includes(pkg);

/**
 * Builds a policy patch that sets protection `key` for `pkg` on/off, folding the legacy
 * protect_apps list into the three separate lists (matching the old panel's behaviour).
 */
export function protPatch(policy, pkg, key, on) {
  const old = policy.protect_apps || [];
  const patch = {};
  for (const [k] of PROT) {
    const list = (policy[k] || []).slice();
    for (const o of old) if (!list.includes(o)) list.push(o);
    if (k === key) {
      const i = list.indexOf(pkg);
      if (on && i < 0) list.push(pkg);
      if (!on && i >= 0) list.splice(i, 1);
    }
    patch[k] = list;
  }
  patch.protect_apps = [];
  return patch;
}

/** Does `pkg` currently have internet, given the firewall policy? */
export function hasNet(policy, pkg) {
  if (!policy.firewall || policy.net_mode === 'all') return true;
  const listed = (policy.net_apps || []).includes(pkg);
  return policy.net_mode === 'allow' ? listed : !listed;
}

/** Patch that grants/denies internet to `pkg` (only meaningful when the firewall limits it). */
export function netPatch(policy, pkg, want) {
  const list = (policy.net_apps || []).slice();
  const listed = policy.net_mode === 'allow' ? want : !want;
  const i = list.indexOf(pkg);
  if (listed && i < 0) list.push(pkg);
  if (!listed && i >= 0) list.splice(i, 1);
  return { net_apps: list };
}

/** Resolve a package name to its label from the app list. */
export const labelOf = (apps, pkg) =>
  pkg === '*' ? 'כל האפליקציות' : (apps.find((a) => a.pkg === pkg)?.label || pkg);
