export function detectInAppBrowser(userAgent: string): string | null {
  const ua = userAgent || '';
  if (/xhslink|xiaohongshu|\bdiscover\//i.test(ua)) return '小红书';
  if (/MicroMessenger/i.test(ua)) return '微信';
  if (/\bQQ\/|\bMQQBrowser\/.*QQ/i.test(ua)) return 'QQ';
  if (/Weibo/i.test(ua)) return '微博';
  return null;
}

export function isIosUserAgent(userAgent: string): boolean {
  const ua = userAgent || '';
  return /iPhone|iPad|iPod/i.test(ua);
}
