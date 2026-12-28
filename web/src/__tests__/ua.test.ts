import { describe, expect, it } from 'vitest';
import { detectInAppBrowser, isIosUserAgent } from '../ua';

describe('in-app browser and platform detection', () => {
  it('detects Xiaohongshu, WeChat, QQ, and Weibo in-app WebViews', () => {
    expect(detectInAppBrowser('Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 discover/8.40.0')).toBe('小红书');
    expect(detectInAppBrowser('Mozilla/5.0 (iPhone; CPU iPhone OS 17_0) xhslink/1.0')).toBe('小红书');
    expect(detectInAppBrowser('Mozilla/5.0 (Linux; Android 14) MicroMessenger/8.0.50')).toBe('微信');
    expect(detectInAppBrowser('Mozilla/5.0 (Linux; Android 14) QQ/9.0.1')).toBe('QQ');
    expect(detectInAppBrowser('Mozilla/5.0 (Linux; Android 14) Weibo__14.0')).toBe('微博');
  });

  it('returns null for normal browsers', () => {
    expect(detectInAppBrowser('Mozilla/5.0 (Linux; Android 14) Chrome/131.0.0.0 Mobile Safari/537.36')).toBeNull();
    expect(detectInAppBrowser('Mozilla/5.0 (iPhone; CPU iPhone OS 18_0) Version/18.0 Mobile Safari/604.1')).toBeNull();
  });

  it('detects iOS user agents so Android APK banners are suppressed on iPhone/iPad', () => {
    expect(isIosUserAgent('Mozilla/5.0 (iPhone; CPU iPhone OS 17_0) MicroMessenger/8.0.50')).toBe(true);
    expect(isIosUserAgent('Mozilla/5.0 (iPad; CPU OS 17_4 like Mac OS X) AppleWebKit/605.1.15')).toBe(true);
    expect(isIosUserAgent('Mozilla/5.0 (Linux; Android 14) MicroMessenger/8.0.50')).toBe(false);
    expect(isIosUserAgent('Mozilla/5.0 (Windows NT 10.0; Win64; x64) Chrome/131.0.0.0')).toBe(false);
  });
});
