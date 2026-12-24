import { describe, expect, it } from 'vitest';
import { computeCardPose, projectMomentum, reconcilePoolSlots, wrapIndex } from '../carousel';

describe('circular coverflow carousel math', () => {
  it('wraps negative and overflow indices seamlessly for circular looping', () => {
    expect(wrapIndex(0, 24)).toBe(0);
    expect(wrapIndex(-1, 24)).toBe(23);
    expect(wrapIndex(24, 24)).toBe(0);
    expect(wrapIndex(-5, 4)).toBe(3);
    expect(wrapIndex(9, 4)).toBe(1);
  });

  it('projects fling momentum in the same sign as velocity', () => {
    expect(projectMomentum(1000)).toBeGreaterThan(50);
    expect(projectMomentum(-1000)).toBeLessThan(-50);
    expect(projectMomentum(0)).toBe(0);
  });

  it('centers active card at full scale and tapers neighbors smoothly', () => {
    const center = computeCardPose(0, 320);
    const right1 = computeCardPose(1, 320);
    const far = computeCardPose(3.2, 320);

    expect(center.scale).toBeCloseTo(1, 4);
    expect(center.opacity).toBeCloseTo(1, 4);
    expect(center.translateX).toBeCloseTo(0, 4);

    expect(right1.scale).toBeLessThan(1);
    expect(right1.scale).toBeGreaterThan(0.75);
    expect(right1.translateX).toBeGreaterThan(200);
    expect(right1.opacity).toBeGreaterThan(0.5);

    expect(far.opacity).toBe(0);
  });

  it('preserves DOM slot identity for visible cards across adjacent swipes to prevent image ghosting', () => {
    // Initial visible window around index 23: [20, 21, 22, 23, 24, 25, 26]
    const initial = [20, 21, 22, 23, 24, 25, 26];
    // Swipe left to index 22: needed window is [19, 20, 21, 22, 23, 24, 25]
    const next = reconcilePoolSlots(initial, [19, 20, 21, 22, 23, 24, 25]);

    // Every still-visible logicalIndex MUST stay in its exact same DOM pool index (zero src overwrite!)
    for (const kept of [20, 21, 22, 23, 24, 25]) {
      expect(next.indexOf(kept)).toBe(initial.indexOf(kept));
    }
    // Only the single off-screen slot (26 at pool index 6) is recycled for the entering edge (19)
    expect(next[6]).toBe(19);
    expect(new Set(next).size).toBe(7);

    // Jumping far reassigns all 7 slots cleanly with zero duplicates
    const jumped = reconcilePoolSlots(next, [100, 101, 102, 103, 104, 105, 106]);
    expect(new Set(jumped)).toEqual(new Set([100, 101, 102, 103, 104, 105, 106]));
  });
});
