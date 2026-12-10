// Secciones válidas de /settings/:section. Archivo aparte para que las rutas no importen el componente
// (Settings se carga de forma diferida y no engorda el bundle inicial)
export const SETTINGS_SECTIONS = ['cash-registers', 'payment-methods', 'reservations'] as const;
export type SettingsSection = (typeof SETTINGS_SECTIONS)[number];
