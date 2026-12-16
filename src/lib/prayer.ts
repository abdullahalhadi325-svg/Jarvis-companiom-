/**
 * Offline prayer times (solar calculation, Hanafi Asr).
 * Default location: Dhaka. Real GPS coordinates replace these once
 * location permission is granted; times shift correctly every day
 * with no internet. Method: Karachi angles (Fajr/Isha 18°), common
 * for Bangladesh madrasa calendars.
 */

export interface PrayerTime {
  id: 'fajr' | 'sunrise' | 'dhuhr' | 'asr' | 'maghrib' | 'isha';
  bn: string;
  en: string;
  minutes: number; // minutes since local midnight
}

export const DHAKA = { lat: 23.8103, lng: 90.4125, tzOffsetHours: 6 };

const rad = (d: number) => (d * Math.PI) / 180;
const deg = (r: number) => (r * 180) / Math.PI;

function julianDay(date: Date): number {
  const y = date.getFullYear();
  const m = date.getMonth() + 1;
  const d = date.getDate();
  const a = Math.floor((14 - m) / 12);
  const yy = y + 4800 - a;
  const mm = m + 12 * a - 3;
  return (
    d + Math.floor((153 * mm + 2) / 5) + 365 * yy +
    Math.floor(yy / 4) - Math.floor(yy / 100) + Math.floor(yy / 400) - 32045
  );
}

/** Sun declination (deg) and equation of time (hours) for a Julian day. */
function sunPosition(jd: number): { declination: number; eqTimeHours: number } {
  const d = jd - 2451545.0;
  const g = rad((357.529 + 0.98560028 * d) % 360);
  const q = (280.459 + 0.98564736 * d) % 360;
  const l = rad((q + 1.915 * Math.sin(g) + 0.02 * Math.sin(2 * g)) % 360);
  const e = rad(23.439 - 0.00000036 * d);
  const ra = deg(Math.atan2(Math.cos(e) * Math.sin(l), Math.cos(l))) / 15;
  const declination = deg(Math.asin(Math.sin(e) * Math.sin(l)));
  let eqTime = q / 15 - ((ra % 24) + 24) % 24;
  if (eqTime > 12) eqTime -= 24;
  if (eqTime < -12) eqTime += 24;
  return { declination, eqTimeHours: eqTime };
}

function hourAngleHours(
  altitudeDeg: number,
  lat: number,
  declination: number,
): number | null {
  const cosH =
    (Math.sin(rad(altitudeDeg)) - Math.sin(rad(lat)) * Math.sin(rad(declination))) /
    (Math.cos(rad(lat)) * Math.cos(rad(declination)));
  if (cosH < -1 || cosH > 1) return null;
  return deg(Math.acos(cosH)) / 15;
}

export function prayerTimes(
  date = new Date(),
  lat = DHAKA.lat,
  lng = DHAKA.lng,
  tzOffsetHours = DHAKA.tzOffsetHours,
): PrayerTime[] {
  const jd = julianDay(date) - lng / 360;
  const { declination, eqTimeHours } = sunPosition(jd);
  const noon = 12 + tzOffsetHours - lng / 15 - eqTimeHours; // local solar noon

  const at = (altitude: number, beforeNoon: boolean): number => {
    const h = hourAngleHours(altitude, lat, declination) ?? 0;
    return (beforeNoon ? noon - h : noon + h) * 60;
  };
  // Hanafi Asr: shadow = 2x object height + noon shadow.
  const asrAltitude = deg(
    Math.atan(1 / (2 + Math.tan(rad(Math.abs(lat - declination))))),
  );

  const list: PrayerTime[] = [
    { id: 'fajr', bn: 'ফজর', en: 'Fajr', minutes: at(-18, true) },
    { id: 'sunrise', bn: 'সূর্যোদয়', en: 'Sunrise', minutes: at(-0.833, true) },
    { id: 'dhuhr', bn: 'যোহর', en: 'Dhuhr', minutes: noon * 60 + 2 },
    { id: 'asr', bn: 'আসর', en: 'Asr', minutes: at(asrAltitude, false) },
    { id: 'maghrib', bn: 'মাগরিব', en: 'Maghrib', minutes: at(-0.833, false) + 2 },
    { id: 'isha', bn: 'এশা', en: 'Isha', minutes: at(-18, false) },
  ];
  return list.map((p) => ({ ...p, minutes: Math.round(p.minutes) }));
}

export function nextPrayer(
  date = new Date(),
  lat?: number,
  lng?: number,
  tz?: number,
): PrayerTime & { tomorrow: boolean } {
  const nowMinutes = date.getHours() * 60 + date.getMinutes();
  const today = prayerTimes(date, lat, lng, tz).filter((p) => p.id !== 'sunrise');
  const upcoming = today.find((p) => p.minutes > nowMinutes);
  if (upcoming) return { ...upcoming, tomorrow: false };
  const tomorrow = new Date(date);
  tomorrow.setDate(tomorrow.getDate() + 1);
  return { ...prayerTimes(tomorrow, lat, lng, tz)[0], tomorrow: true };
}

export function formatMinutes(minutes: number, language: 'bn' | 'en'): string {
  const h24 = Math.floor(minutes / 60) % 24;
  const m = minutes % 60;
  const period = h24 < 12 ? (language === 'bn' ? 'সকাল' : 'AM') : h24 < 17
    ? (language === 'bn' ? 'দুপুর' : 'PM')
    : h24 < 19 ? (language === 'bn' ? 'বিকাল' : 'PM') : (language === 'bn' ? 'রাত' : 'PM');
  const h12 = h24 % 12 === 0 ? 12 : h24 % 12;
  const mm = String(m).padStart(2, '0');
  return language === 'bn' ? `${period} ${h12}:${mm}` : `${h12}:${mm} ${period}`;
}
