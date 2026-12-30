import test from 'node:test';
import assert from 'node:assert/strict';

import { formatMoney } from '@/utils/money';
import {
  clearCity,
  clearUserLocation,
  findCityByCodeOrName,
  formatDistance,
  getLandmarksForCity,
  getSavedCity,
  getSavedUserLocation,
  haversineMeters,
  matchLandmarkByAddress,
  saveCity,
  saveUserLocation,
} from '@/utils/userLocation';
import { clearToken, getToken, setToken } from '@/utils/token';
import { isLoggedIn, requireLogin } from '@/utils/authGuard';

function installMockUni() {
  const storage = new Map<string, unknown>();
  const toasts: unknown[] = [];
  const navigations: string[] = [];
  (globalThis as Record<string, unknown>).uni = {
    getStorageSync: (k: string) => (storage.has(k) ? storage.get(k) : ''),
    setStorageSync: (k: string, v: unknown) => {
      storage.set(k, v);
    },
    removeStorageSync: (k: string) => {
      storage.delete(k);
    },
    showToast: (opts: unknown) => {
      toasts.push(opts);
    },
    navigateTo: (opts: { url: string }) => {
      navigations.push(opts.url);
    },
  };
  return { storage, toasts, navigations };
}

test('formatMoney handles CNY, foreign currencies, and empty inputs', () => {
  assert.equal(formatMoney('1200.00'), '¥1200.00');
  assert.equal(formatMoney('99.50', 'USD'), 'USD 99.50');
  assert.equal(formatMoney(undefined), '0.00');
  assert.equal(formatMoney(''), '0.00');
});

test('haversineMeters and formatDistance compute accurate geodesic distances', () => {
  assert.equal(haversineMeters(31.224, 121.445, 31.224, 121.445), 0);
  // Shanghai Jing'an Temple (31.224, 121.445) <-> People's Square (31.232, 121.475) ~2.9–3.1 km
  const dist = haversineMeters(31.224, 121.445, 31.232, 121.475);
  assert.ok(dist >= 2800 && dist <= 3200, `Expected ~3000m, got ${dist}m`);

  assert.equal(formatDistance(450), '450m');
  assert.equal(formatDistance(1000), '1km');
  assert.equal(formatDistance(1540), '1.5km');
  assert.equal(formatDistance(12400), '12km');
  assert.equal(formatDistance(null), '');
  assert.equal(formatDistance(Number.NaN), '');
});

test('findCityByCodeOrName, landmarks, and persisted location helpers work consistently', () => {
  installMockUni();

  assert.equal(findCityByCodeOrName('上海市')?.code, 'SHANGHAI');
  assert.equal(findCityByCodeOrName('beijing')?.name, '北京');
  assert.equal(findCityByCodeOrName('火星'), null);

  const bjLandmarks = getLandmarksForCity('BEIJING');
  assert.ok(bjLandmarks.length >= 3);
  assert.ok(bjLandmarks.every((l) => l.cityCode === 'BEIJING'));

  assert.equal(matchLandmarkByAddress('望京SOHO', 'BEIJING')?.cityCode, 'BEIJING');
  assert.equal(matchLandmarkByAddress('   '), null);

  const sh = findCityByCodeOrName('上海')!;
  saveCity(sh);
  assert.equal(getSavedCity()?.code, 'SHANGHAI');
  clearCity();
  assert.equal(getSavedCity(), null);

  saveUserLocation({
    label: '静安寺',
    address: '上海市静安区',
    latitude: 31.224,
    longitude: 121.445,
    cityCode: 'SHANGHAI',
    cityName: '上海',
    source: 'PRESET',
  });
  assert.equal(getSavedUserLocation()?.label, '静安寺');
  clearUserLocation();
  assert.equal(getSavedUserLocation(), null);
});

test('authGuard enforces login redirect when anonymous and passes when authenticated', () => {
  const { toasts, navigations } = installMockUni();
  clearToken();
  assert.equal(getToken(), '');
  assert.equal(isLoggedIn(), false);

  const allowedAnon = requireLogin('/pages/bill/list?tab=unpaid');
  assert.equal(allowedAnon, false);
  assert.equal(toasts.length, 1);
  assert.equal(navigations[0], '/pages/login/index?redirect=%2Fpages%2Fbill%2Flist%3Ftab%3Dunpaid');

  setToken('miniapp-jwt-123');
  assert.equal(isLoggedIn(), true);
  assert.equal(requireLogin('/pages/bill/list'), true);
  assert.equal(navigations.length, 1);
});
