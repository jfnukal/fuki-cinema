// Přepis pravidel z Media.kt a WallpaperProviderService.kt (Overflight, commit v repu spocky, 12/2026).
export function coUkazeOverflight(json, { video4k = false, hdr = false, nahrada = true } = {}) {
  if (!json.trim().startsWith('[')) return []
  return JSON.parse(json).map((m) => {
    const g = (k) => m[k] ?? ''
    const sNahradou = [video4k && hdr && g('url_4k_hdr'), video4k && g('url_4k'), hdr && g('url_1080p_hdr'), g('url_1080p'), g('url_img')].find(Boolean) ?? g('url_1080p')
    if (nahrada) return sNahradou
    return g(video4k ? (hdr ? 'url_4k_hdr' : 'url_4k') : (hdr ? 'url_1080p_hdr' : 'url_1080p'))
  }).filter(Boolean)
}
