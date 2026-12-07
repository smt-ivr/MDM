// Loaded before the module graph. Holds only values the panel needs before it
// has talked to the server (none are secret). Everything else comes from the API.
window.MDM = {
  // Fallback brand text until /auth/options is read.
  brand_name: 'SMT MDM',
  brand_dev: 'ניהול מכשירים',
};
