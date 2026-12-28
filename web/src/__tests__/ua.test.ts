import { describe, expect, it } from 'vitest';
import { detectInAppBrowser, isIosUserAgent } from '../ua';

describe('in-app browser and platform detection', () => {
  it('detects common mobile in-app WebViews', () => {
    expect(detectInAppBrowser('Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 discover/8.40.0')).toBe(true);
    expect(detectInAppBrowser('Mozilla/5.0 (iPhone; CPU iPhone OS 17_0) xhslink/1.0')).toBe(true);
    expect(detectInAppBrowser('Mozilla/5.0 (Linux; Android 14) MicroMessenger/8.0.50')).toBe(true);
    expect(detectInAppBrowser('Mozilla/5.0 (Linux; Android 14) QQ/9.0.1')).toBe(true);
    expect(detectInAppBrowser('Mozilla/5.0 (Linux; Android 14) Weibo__14.0')).toBe(true);
    expect(detectInAppBrowser('Mozilla/5.0 (Linux; Android 14; Pixel 8; wv) AppleWebKit/537.36')).toBe(true);
  });

  it('returns false for normal browsers', () => {
    expect(detectInAppBrowser('Mozilla/5.0 (Linux; Android 14) Chrome/131.0.0.0 Mobile Safari/537.36')).toBe(false);
    expect(detectInAppBrowser('Mozilla/5.0 (iPhone; CPU iPhone OS 18_0) Version/18.0 Mobile Safari/604.1')).toBe(false);
  });

  it('detects iOS user agents so Android APK banners are suppressed on iPhone/iPad', () => {
    expect(isIosUserAgent('Mozilla/5.0 (iPhone; CPU iPhone OS 17_0) MicroMessenger/8.0.50')).toBe(true);
    expect(isIosUserAgent('Mozilla/5.0 (iPad; CPU OS 17_4 like Mac OS X) AppleWebKit/605.1.15')).toBe(true);
    expect(isIosUserAgent('Mozilla/5.0 (Linux; Android 14) MicroMessenger/8.0.50')).toBe(false);
    expect(isIosUserAgent('Mozilla/5.0 (Windows NT 10.0; Win64; x64) Chrome/131.0.0.0')).toBe(false);
  });
});
