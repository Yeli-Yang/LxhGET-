export function detectInAppBrowser(userAgent: string): boolean {
  const ua = userAgent || '';
  return /MicroMessenger|MQQBrowser\/.*QQ|\bQQ\/|Weibo|xhslink|\bdiscover\/|; wv\)/i.test(ua);
}

export function isIosUserAgent(userAgent: string): boolean {
  const ua = userAgent || '';
  return /iPhone|iPad|iPod/i.test(ua);
}
