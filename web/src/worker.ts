/**
 * lxh.yeliyang.cn 边缘限流 Worker。
 *
 * 只有 `/downloads/app/*`（Android 安装包下载）会进入本 Worker
 * （wrangler.jsonc 里 `assets.run_worker_first: ["/downloads/app/*"]`），
 * 其余静态资源直接由 Workers Static Assets 边缘直出，不消耗 Worker 调用额度。
 *
 * 策略「宁松勿误伤」：按客户端 IP（IPv6 归并 /64，避免终端换地址绕过）计数，
 * 限流绑定为宽松阈值（30 次 / 60 秒 / 数据中心）；超限返回 429 纯文本，
 * 不返回 HTML 质询页，客户端（OkHttp）不会误解析。
 * 限流绑定缺失或调用异常时 fail-open，正常放行下载。
 */

export interface Env {
  ASSETS: { fetch: (request: Request) => Promise<Response> };
  APK_LIMITER?: {
    limit: (opts: { key: string }) => Promise<{ success: boolean }>;
  };
}

const APK_PREFIX = '/downloads/app/';

/** 客户端 IP 归一化：IPv6 取 /64 前缀，IPv4 保持原样。 */
export function rateLimitKey(request: Request): string {
  const ip = (request.headers.get('CF-Connecting-IP') ?? '').trim();
  if (!ip) return 'unknown';
  if (!ip.includes(':')) return `ipv4:${ip}`;

  // 展开 IPv4-mapped (::ffff:a.b.c.d) 直接按 IPv4 处理
  const lower = ip.toLowerCase();
  if (lower.startsWith('::ffff:')) return `ipv4:${lower.slice(7)}`;

  const [head, tail] = lower.split('::');
  const headParts = head ? head.split(':').filter(Boolean) : [];
  const tailParts = tail ? tail.split(':').filter(Boolean) : [];
  // 补齐到 8 组再取前 4 组（/64）
  const groups: string[] = [];
  if (lower.includes('::')) {
    const fill = 8 - headParts.length - tailParts.length;
    groups.push(...headParts, ...Array(Math.max(0, fill)).fill('0'), ...tailParts);
  } else {
    groups.push(...headParts);
  }
  groups.forEach((g, i) => (groups[i] = g.replace(/^0+(?=.)/, '') || '0'));
  return `ipv6:${groups.slice(0, 4).join(':')}::/64`;
}

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    const url = new URL(request.url);

    if (url.pathname.startsWith(APK_PREFIX) && env.APK_LIMITER) {
      try {
        const { success } = await env.APK_LIMITER.limit({ key: rateLimitKey(request) });
        if (!success) {
          return new Response('下载过于频繁，请稍后再试（Too Many Requests）\n', {
            status: 429,
            headers: {
              'content-type': 'text/plain; charset=utf-8',
              'cache-control': 'no-store',
              'retry-after': '60',
              'x-content-type-options': 'nosniff',
            },
          });
        }
      } catch {
        // fail-open：限流不可用时不影响正常下载
      }
    }

    return env.ASSETS.fetch(request);
  },
};
