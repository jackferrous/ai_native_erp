/** 数字转中文读法（用于生产数量校验参考，防止位数错误导致量级事故）。 */

const DIGITS = ['零', '一', '二', '三', '四', '五', '六', '七', '八', '九'];
const UNITS = ['', '十', '百', '千'];
const BIG_UNITS = ['', '万', '亿', '兆'];

/** 将 0~9999 的四位数字转为中文（内部函数）。 */
function sectionToZh(n: number): string {
  let s = '';
  const str = String(n);
  let zeroPending = false;
  for (let i = 0; i < str.length; i++) {
    const d = Number(str[i]);
    const unit = UNITS[str.length - 1 - i];
    if (d === 0) {
      zeroPending = true;
    } else {
      if (zeroPending && s) s += '零';
      zeroPending = false;
      s += DIGITS[d] + unit;
    }
  }
  return s;
}

/** 整数转中文读法，支持到兆级（如 10000 → 一万，1002 → 一千零二）。 */
export function numberToZh(value: number | string): string {
  const n = Number(value);
  if (!Number.isFinite(n)) return '';
  const int = Math.floor(Math.abs(n));
  if (int === 0) return '零';
  const negative = n < 0 ? '负' : '';

  const groups: number[] = [];
  let rest = int;
  while (rest > 0) {
    groups.unshift(rest % 10000);
    rest = Math.floor(rest / 10000);
  }
  let out = '';
  groups.forEach((g, idx) => {
    const bigUnit = BIG_UNITS[groups.length - 1 - idx];
    if (g === 0) {
      if (out && !out.endsWith('零')) out += '零';
    } else {
      // 段间补零：如前一段非零且本段不足 1000，需要补「零」
      if (out && g < 1000 && !out.endsWith('零')) out += '零';
      out += sectionToZh(g) + bigUnit;
    }
  });
  return negative + out.replace(/零+$/, '');
}

/** 数量参考文案：如「10000 → 一万（仅供参考，不可修改）」。 */
export function quantityHint(value: number | string): string {
  const zh = numberToZh(value);
  return zh ? `中文转译：${zh}（仅供参考，请核对量级）` : '';
}
