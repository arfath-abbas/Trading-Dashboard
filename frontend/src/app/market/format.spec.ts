import { changeFraction, direction, formatChange, formatCount, formatPrice } from './format';

describe('format', () => {
  it('formats cents as prices with two decimals, and unknown as a dash', () => {
    expect(formatPrice(10_250)).toBe('102.50');
    expect(formatPrice(123_456_789)).toBe('1,234,567.89');
    expect(formatPrice(0)).toBe('\u2013');
  });

  it('formats counts with thousands separators', () => {
    expect(formatCount(1_200)).toBe('1,200');
  });

  it('computes the change from the start price', () => {
    expect(changeFraction(10_100, 10_000)).toBeCloseTo(0.01);
    expect(changeFraction(0, 10_000)).toBeNull();
  });

  it('shows direction with an arrow and sign, not just colour', () => {
    expect(formatChange(0.0123)).toBe('\u25B2 +1.23%');
    expect(formatChange(-0.005)).toBe('\u25BC \u22120.50%');
    expect(formatChange(0)).toBe('0.00%');
    expect(formatChange(0.00001)).toBe('0.00%');
    expect(formatChange(null)).toBe('\u2013');
  });

  it('classifies direction, treating tiny changes as flat', () => {
    expect(direction(0.01)).toBe('up');
    expect(direction(-0.01)).toBe('down');
    expect(direction(0.00001)).toBe('flat');
    expect(direction(null)).toBe('flat');
  });
});
