import { describe, expect, it } from 'vitest';
import { nextPrayer, prayerTimes } from './prayer';

describe('prayerTimes (Dhaka)', () => {
  it('returns six ordered times in a sane range', () => {
    const times = prayerTimes(new Date(2026, 11, 16));
    expect(times.map((t) => t.id)).toEqual([
      'fajr', 'sunrise', 'dhuhr', 'asr', 'maghrib', 'isha',
    ]);
    for (let i = 1; i < times.length; i++) {
      expect(times[i].minutes).toBeGreaterThan(times[i - 1].minutes);
    }
    // Dhaka mid-December: Fajr ~5:10-5:30, Maghrib ~5:15-5:30 PM.
    expect(times[0].minutes).toBeGreaterThan(290);
    expect(times[0].minutes).toBeLessThan(350);
    expect(times[4].minutes).toBeGreaterThan(1010);
    expect(times[4].minutes).toBeLessThan(1070);
  });

  it('nextPrayer rolls to tomorrow Fajr late at night', () => {
    const late = new Date(2026, 11, 16, 23, 30);
    const next = nextPrayer(late);
    expect(next.id).toBe('fajr');
    expect(next.tomorrow).toBe(true);
  });
});
