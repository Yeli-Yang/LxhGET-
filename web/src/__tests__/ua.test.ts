import { describe, expect, it } from 'vitest';
import { detectInAppBrowser } from '../ua';

describe('in-app browser detection', () => {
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
});
