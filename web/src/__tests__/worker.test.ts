import { describe, expect, it, vi } from 'vitest';
import worker, { Env, rateLimitKey } from '../worker';

function makeReq(path: string, ip?: string): Request {
  const headers = new Headers();
  if (ip !== undefined) headers.set('CF-Connecting-IP', ip);
  return new Request(`https://lxh.yeliyang.cn${path}`, { headers });
}

describe('worker rateLimitKey', () => {
  it('normalizes IPv4, IPv4-mapped IPv6, full/compressed IPv6 /64, and missing IP', () => {
    expect(rateLimitKey(makeReq('/downloads/app/a.apk'))).toBe('unknown');
    expect(rateLimitKey(makeReq('/downloads/app/a.apk', '203.0.113.42'))).toBe('ipv4:203.0.113.42');
    expect(rateLimitKey(makeReq('/downloads/app/a.apk', '::ffff:203.0.113.42'))).toBe('ipv4:203.0.113.42');
    expect(rateLimitKey(makeReq('/downloads/app/a.apk', '2001:0db8:0001:0000:abcd::9'))).toBe('ipv6:2001:db8:1:0::/64');
    expect(rateLimitKey(makeReq('/downloads/app/a.apk', '2001:db8::1'))).toBe('ipv6:2001:db8:0:0::/64');
    expect(rateLimitKey(makeReq('/downloads/app/a.apk', '::1'))).toBe('ipv6:0:0:0:0::/64');
  });
});

describe('worker fetch', () => {
  it('bypasses limiter for non-APK paths and forwards to ASSETS', async () => {
    const assetsFetch = vi.fn(async () => new Response('ok', { status: 200 }));
    const limit = vi.fn(async () => ({ success: false }));
    const env: Env = { ASSETS: { fetch: assetsFetch }, APK_LIMITER: { limit } };

    const res = await worker.fetch(makeReq('/v1/manifest.json', '203.0.113.1'), env);
    expect(res.status).toBe(200);
    expect(limit).not.toHaveBeenCalled();
    expect(assetsFetch).toHaveBeenCalledOnce();
  });

  it('returns plain-text 429 with Retry-After when APK download exceeds rate limit', async () => {
    const assetsFetch = vi.fn(async () => new Response('apk', { status: 200 }));
    const limit = vi.fn(async () => ({ success: false }));
    const env: Env = { ASSETS: { fetch: assetsFetch }, APK_LIMITER: { limit } };

    const res = await worker.fetch(makeReq('/downloads/app/lxh-wallpaper-1.2.0.apk', '203.0.113.9'), env);
    expect(res.status).toBe(429);
    expect(res.headers.get('content-type')).toContain('text/plain');
    expect(res.headers.get('retry-after')).toBe('60');
    expect(limit).toHaveBeenCalledWith({ key: 'ipv4:203.0.113.9' });
    expect(assetsFetch).not.toHaveBeenCalled();
  });

  it('fails open to ASSETS when limiter throws', async () => {
    const assetsFetch = vi.fn(async () => new Response('apk-ok', { status: 200 }));
    const limit = vi.fn(async () => {
      throw new Error('binding down');
    });
    const env: Env = { ASSETS: { fetch: assetsFetch }, APK_LIMITER: { limit } };

    const res = await worker.fetch(makeReq('/downloads/app/lxh-wallpaper-1.2.0.apk', '203.0.113.9'), env);
    expect(res.status).toBe(200);
    expect(assetsFetch).toHaveBeenCalledOnce();
  });
});
