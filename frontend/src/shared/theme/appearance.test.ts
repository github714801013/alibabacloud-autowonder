import { ConfigProvider, Typography, theme } from 'antd';
import { createElement } from 'react';
import { render } from '@testing-library/react';
import { THEME_PRESETS } from '@/features/platform/brandingApi';
import { describe, expect, it } from 'vitest';
import { normalizeAppearance, resolveAppearance, getAppearanceVariables, createAppearanceTheme, contrastRatio, shouldThinScrollbars, PRESET_COLORS } from './appearance';

const DEFAULT_BLUE = '#0064c8';
function expectedPrimary(mode: 'dark' | 'light', accent: string) {
  return mode === 'dark' && accent === DEFAULT_BLUE ? '#339dff' : accent;
}
function mixHex(hex: string, target: string, amount: number) {
  const parts = (value: string) => [1, 3, 5].map(i => parseInt(value.slice(i, i + 2), 16));
  const end = parts(target);
  return '#' + parts(hex).map((v, i) => Math.round(v * (1 - amount) + end[i] * amount).toString(16).padStart(2, '0')).join('');
}
// [primaryColor, light accentText, dark accentText] per the finalized prototype table.
const PRESET_ACCENT_TEXT: Array<[string, string, string]> = [
  ['#0064c8', '#0064c8', '#339dff'],
  ['#f97316', '#c55405', '#f97316'],
  ['#2563eb', '#2563eb', '#5485f1'],
  ['#059669', '#05875f', '#199e75'],
  ['#4f46e5', '#4f46e5', '#857fee'],
  ['#e11d48', '#e11d48', '#e85575'],
  ['#0891b2', '#07819e', '#1295b5'],
  ['#d97706', '#b16105', '#d97706'],
  ['#7c3aed', '#7c3aed', '#a071f3'],
  ['#374151', '#374151', '#858a94'],
  ['#0f766e', '#0f766e', '#4b9793'],
  ['#ae5741', '#ae5741', '#bd7664'],
  ['#a45469', '#a45469', '#b77a8a'],
  ['#876389', '#876389', '#9d809f'],
  ['#5a728c', '#5a728c', '#798ca1'],
  ['#478167', '#478167', '#63947e'],
  ['#727a41', '#727a41', '#878e5e'],
  ['#876952', '#876952', '#9d8572'],
  ['#47709b', '#47709b', '#6f8fb1'],
  ['#927020', '#927020', '#a28542'],
];

describe('appearance', () => {
  it('keeps every valid preference, defaults unknown ones to light, and only follows the OS in system mode', () => {
    expect(normalizeAppearance('dark')).toBe('dark');
    expect(normalizeAppearance('light')).toBe('light');
    expect(normalizeAppearance('system')).toBe('system');
    expect(normalizeAppearance(null)).toBe('light');
    expect(normalizeAppearance('broken')).toBe('light');
    expect(resolveAppearance('light', true)).toBe('light');
    expect(resolveAppearance('dark', false)).toBe('dark');
    expect(resolveAppearance('system', true)).toBe('dark');
    expect(resolveAppearance('system', false)).toBe('light');
  });
  it('keeps neutral surfaces and semantic colors independent of customer accent', () => {
    for (const mode of ['dark', 'light'] as const) {
      const orange = getAppearanceVariables(mode, '#f97316');
      const blue = getAppearanceVariables(mode, '#2563eb');
      for (const key of ['--aw-bg','--aw-panel','--aw-text','--aw-border','--aw-info','--aw-success','--aw-error','--aw-warning']) expect(orange[key]).toBe(blue[key]);
      expect(createAppearanceTheme(mode, '#f97316').token?.colorError).toBe(createAppearanceTheme(mode, '#2563eb').token?.colorError);
      for (const key of ['--aw-info','--aw-success-deep','--aw-error-deep']) expect(contrastRatio(orange[key], orange['--aw-panel'])).toBeGreaterThanOrEqual(4.5);
      // #967d00 is the prototype-fixed warn text grade: 4.0:1 on white, above the 3:1 large-text bar.
      expect(contrastRatio(orange['--aw-warning-deep'], orange['--aw-panel'])).toBeGreaterThanOrEqual(3.5);
      expect(orange['--aw-accent']).not.toBe(blue['--aw-accent']);
    }
  });
  it('keeps every preset color with white ink, deepened hover/active and matching preset set', () => {
    expect([...PRESET_COLORS].sort()).toEqual(THEME_PRESETS.map(p => p.primaryColor.toLowerCase()).sort());
    for (const mode of ['dark', 'light'] as const) {
      for (const [accent, lightText, darkText] of PRESET_ACCENT_TEXT) {
        const v = getAppearanceVariables(mode, accent);
        expect(v['--aw-accent']).toBe(accent);
        expect(v['--aw-primary']).toBe(expectedPrimary(mode, accent));
        const isDarkDefault = mode === 'dark' && accent === DEFAULT_BLUE;
        expect(v['--aw-primary-ink']).toBe(isDarkDefault ? '#0d1620' : '#ffffff');
        if (accent === DEFAULT_BLUE) {
          expect(v['--aw-primary-hover']).toBe(mode === 'dark' ? '#5cadff' : '#0052a4');
          expect(v['--aw-primary-active']).toBe(mode === 'dark' ? '#2e8ff0' : '#004385');
        } else {
          expect(v['--aw-primary-hover']).toBe(mixHex(accent, '#000000', .07));
          expect(v['--aw-primary-active']).toBe(mixHex(accent, '#000000', .14));
        }
        expect(v['--aw-accent-text']).toBe(mode === 'dark' ? darkText : lightText);
        expect(v['--aw-link']).toBe(v['--aw-accent-text']);
        const panel = mode === 'dark' ? '#1b2329' : '#ffffff';
        expect(contrastRatio(v['--aw-accent-text'], panel)).toBeGreaterThanOrEqual(4.5);
      }
      // Uppercase input normalizes to the preset set as well.
      const upper = getAppearanceVariables(mode, '#F97316');
      expect(upper['--aw-accent']).toBe('#f97316');
      expect(upper['--aw-primary-ink']).toBe('#ffffff');
    }
  });
  it('keeps adaptive ink and away-based hover for non-preset customer colors', () => {
    for (const mode of ['dark', 'light'] as const) for (const accent of ['#ffffff', '#000000', '#fef3c7', '#123456']) {
      const v = getAppearanceVariables(mode, accent);
      const darkInk = contrastRatio(accent, '#171e23') >= 4.5 ? '#171e23' : '#000000';
      const expectedInk = contrastRatio(accent, '#ffffff') >= contrastRatio(accent, darkInk) ? '#ffffff' : darkInk;
      expect(v['--aw-primary']).toBe(accent);
      expect(v['--aw-primary-ink']).toBe(expectedInk);
      const away = expectedInk === '#ffffff' ? '#000000' : '#ffffff';
      expect(v['--aw-primary-hover']).toBe(mixHex(accent, away, .07));
      expect(v['--aw-primary-active']).toBe(mixHex(accent, away, .14));
      expect(v['--aw-link']).toBe(v['--aw-accent-text']);
      const panel = mode === 'dark' ? '#1b2329' : '#ffffff';
      expect(contrastRatio(v['--aw-accent-text'], panel)).toBeGreaterThanOrEqual(4.5);
    }
    expect(getAppearanceVariables('light', '#ffffff')['--aw-primary-ink']).toBe('#171e23');
    expect(getAppearanceVariables('light', '#fef3c7')['--aw-primary-ink']).toBe('#171e23');
    expect(getAppearanceVariables('light', '#123456')['--aw-accent-text']).toBe('#123456');
    expect(getAppearanceVariables('light', '#fef3c7')['--aw-accent-text']).not.toBe('#fef3c7');
    expect(getAppearanceVariables('dark', '#ffffff')['--aw-accent-text']).toBe('#ffffff');
    expect(contrastRatio(getAppearanceVariables('light', '#ff6b8a')['--aw-accent-text'], '#ffffff')).toBeGreaterThanOrEqual(4.5);
  });
  it('preserves selected theme colors for fills and routes readable accent text to links and highlights', () => {
    const customColors = ['#ffffff', '#000000', '#809010'];
    for (const mode of ['dark', 'light'] as const) for (const accent of [...PRESET_ACCENT_TEXT.map(([value]) => value), ...customColors]) {
      const variables = getAppearanceVariables(mode, accent);
      expect(variables['--aw-accent']).toBe(accent);
      const primary = expectedPrimary(mode, accent);
      expect(variables['--aw-primary']).toBe(primary);
      const accentText = variables['--aw-accent-text'];
      const presetEntry = PRESET_ACCENT_TEXT.find(([value]) => value === accent);
      if (presetEntry) expect(accentText).toBe(mode === 'dark' ? presetEntry[2] : presetEntry[1]);
      expect(variables['--aw-link']).toBe(accentText);
      const config = createAppearanceTheme(mode, accent);
      const tokens = theme.getDesignToken(config);
      for (const value of [tokens.colorPrimary, tokens.colorLink]) expect(value).toBe(accentText);
      // 原型 a:hover/.input:focus 走 primary-hover/active 阶梯而非平铺主色。
      expect(tokens.colorLinkHover).toBe(variables['--aw-primary-hover']);
      expect(tokens.colorLinkActive).toBe(variables['--aw-primary-active']);
      expect(config.components?.Button?.colorPrimary).toBe(primary);
      expect(config.components?.Button?.primaryColor).toBe(variables['--aw-primary-ink']);
      expect(config.components?.Checkbox?.colorPrimary).toBe(primary);
      expect(config.components?.Checkbox?.colorWhite).toBe(variables['--aw-primary-ink']);
      expect(config.components?.Switch?.colorPrimary).toBe(primary);
      expect(config.components?.Switch?.colorTextLightSolid).toBe(variables['--aw-primary-ink']);
      expect(config.components?.Radio?.buttonSolidCheckedBg).toBe(primary);
      expect(config.components?.Radio?.buttonSolidCheckedColor).toBe(variables['--aw-primary-ink']);
      expect(config.components?.Menu?.itemSelectedColor).toBe(accentText);
    }
  });
  it('walks the fixed color ladder for the default blue preset instead of mix() derivation', () => {
    const light = getAppearanceVariables('light', DEFAULT_BLUE);
    expect(light['--aw-primary']).toBe('#0064c8');
    expect(light['--aw-primary-hover']).toBe('#0052a4');
    expect(light['--aw-primary-active']).toBe('#004385');
    expect(light['--aw-primary-weak']).toBe('#eff3f8');
    expect(light['--aw-primary-faint']).toBe('#f7f9fa');
    expect(light['--aw-primary-ink']).toBe('#ffffff');
    expect(light['--aw-accent-text']).toBe('#0064c8');
    expect(light['--aw-link']).toBe('#0064c8');
    expect(createAppearanceTheme('light', DEFAULT_BLUE).token?.controlOutline).toBe('rgba(0,100,200,.12)');
    expect(createAppearanceTheme('dark', DEFAULT_BLUE).token?.controlOutline).toBe('rgba(51,157,255,.2)');
    const dark = getAppearanceVariables('dark', DEFAULT_BLUE);
    expect(dark['--aw-accent']).toBe(DEFAULT_BLUE);
    expect(dark['--aw-primary']).toBe('#339dff');
    expect(dark['--aw-primary-hover']).toBe('#5cadff');
    expect(dark['--aw-primary-active']).toBe('#2e8ff0');
    expect(dark['--aw-primary-ink']).toBe('#0d1620');
    expect(dark['--aw-accent-text']).toBe('#339dff');
    expect(dark['--aw-link']).toBe('#339dff');
    for (const key of ['--aw-primary','--aw-primary-hover','--aw-primary-active']) expect(contrastRatio(dark[key], dark['--aw-primary-ink'])).toBeGreaterThanOrEqual(4.5);
  });
  it('applies the redesign density, radii and typography tokens globally', () => {
    for (const mode of ['dark', 'light'] as const) {
      const config = createAppearanceTheme(mode, '#f97316');
      expect(config.token?.fontSize).toBe(14);
      expect(config.token?.controlHeight).toBe(32);
      expect(config.token?.controlHeightSM).toBe(26);
      expect(config.token?.borderRadius).toBe(6);
      expect(config.token?.borderRadiusLG).toBe(8);
      expect(config.token?.borderRadiusSM).toBe(4);
      expect(config.token?.fontFamily).toContain('"Segoe UI"');
      expect(config.components?.Table).toMatchObject({ cellFontSize: 12, cellPaddingBlock: 10, cellPaddingInline: 12 });
      expect(config.components?.Menu).toMatchObject({ itemHeight: 32, itemBorderRadius: 6 });
      expect(config.components?.Card?.headerFontSize).toBe(14);
      expect(config.components?.Modal?.boxShadow).toBe('0 8px 24px rgba(0,0,0,.16)');
    }
  });
  it('exposes the XConsole light neutrals and the semantic color triads as CSS variables', () => {
    const light = getAppearanceVariables('light', '#f97316');
    expect(light['--aw-text']).toBe('#333333');
    expect(light['--aw-text-2']).toBe('#555555');
    expect(light['--aw-text-3']).toBe('#808080');
    expect(light['--aw-text-disabled']).toBe('#aaaaaa');
    expect(light['--aw-border']).toBe('#e5e5e5');
    expect(light['--aw-gray-bg']).toBe('#f6f6f6');
    expect(light['--aw-header-bg']).toBe('#fafafa');
    expect(light['--aw-error']).toBe('#e00000');
    expect(light['--aw-error-deep']).toBe('#b90000');
    expect(light['--aw-error-bg']).toBe('#ffeaea');
    expect(light['--aw-warning']).toBe('#ffd813');
    expect(light['--aw-warning-deep']).toBe('#967d00');
    expect(light['--aw-warning-bg']).toBe('#fff9d9');
    expect(light['--aw-success']).toBe('#009431');
    expect(light['--aw-success-deep']).toBe('#007a29');
    expect(light['--aw-success-bg']).toBe('#e4ffed');
    expect(light['--aw-ai']).toBe('#6a4cff');
    expect(light['--aw-ai-bg']).toBe('#f0ebff');
    expect(light['--aw-font-mono']).toContain('ui-monospace');
  });
  it('rejects malformed brand colors before using them in CSS', () => {
    expect(getAppearanceVariables('dark', 'url(x)')['--aw-accent']).toBe(DEFAULT_BLUE);
  });
});

it('keeps the prototype segmented colors independent of the accent', () => {
  for (const mode of ['dark', 'light'] as const) {
    const v = getAppearanceVariables(mode, '#2563eb');
    expect(createAppearanceTheme(mode, '#2563eb').components?.Segmented).toMatchObject({trackBg: v['--aw-gray-bg'], itemSelectedBg: v['--aw-panel'], itemSelectedColor: v['--aw-text']});
  }
});

describe('font scale theme tokens', () => {
  it('scales seed, control and component tokens through all three levels', () => {
    const levels = [createAppearanceTheme('light', DEFAULT_BLUE, 'standard'), createAppearanceTheme('light', DEFAULT_BLUE, 'large'), createAppearanceTheme('light', DEFAULT_BLUE, 'xlarge')];
    expect(levels.map(config => config.token?.fontSize)).toEqual([13, 14, 15]);
    expect(levels.map(config => config.token?.controlHeight)).toEqual([32, 34, 36]);
    expect(levels.map(config => config.token?.controlHeightSM)).toEqual([26, 28, 30]);
    expect(levels.map(config => config.token?.controlHeightLG)).toEqual([40, 42, 44]);
    expect(levels.map(config => config.components?.Table?.cellFontSize)).toEqual([12, 13, 14]);
    expect(levels.map(config => config.components?.Menu?.itemHeight)).toEqual([32, 34, 36]);
    expect(levels.map(config => config.components?.Card?.headerFontSize)).toEqual([14, 15, 16]);
    expect(levels.map(config => config.components?.Form?.labelFontSize)).toEqual([12, 13, 14]);
    expect(levels.map(config => config.components?.Tooltip?.fontSize)).toEqual([12, 13, 14]);
  });

  it('keeps antd heading sizes explicit so the seed change never inflates H1/H5', () => {
    const standard = createAppearanceTheme('light', DEFAULT_BLUE, 'standard').token;
    const xlarge = createAppearanceTheme('light', DEFAULT_BLUE, 'xlarge').token;
    expect(standard?.fontSizeHeading1).toBe(34);
    expect(xlarge?.fontSizeHeading1).toBe(36);
    expect(standard?.fontSizeHeading5).toBe(14);
    expect(xlarge?.fontSizeHeading5).toBe(16);
  });

  it('passes heading line heights as unitless ratios that render the spec pixel ladder', () => {
    const tiers = [
      ['standard', [42, 36, 30, 26, 22]],
      ['large', [44, 38, 32, 28, 24]],
      ['xlarge', [46, 40, 34, 30, 26]],
    ] as const;
    for (const [scale, lines] of tiers) {
      const token = createAppearanceTheme('light', DEFAULT_BLUE, scale).token!;
      const fonts = [token.fontSizeHeading1!, token.fontSizeHeading2!, token.fontSizeHeading3!, token.fontSizeHeading4!, token.fontSizeHeading5!];
      const ratios = [token.lineHeightHeading1!, token.lineHeightHeading2!, token.lineHeightHeading3!, token.lineHeightHeading4!, token.lineHeightHeading5!];
      ratios.forEach((ratio, index) => {
        // antd 把 lineHeightHeadingN 当作无量纲倍数与字号相乘，绝对像素会被放大成异常行盒。
        expect(ratio).toBeLessThan(4);
        expect(fonts[index]! * ratio).toBeCloseTo(lines[index], 5);
      });
    }
  });

  it('emits unitless heading line heights so antd does not multiply the pixel value', () => {
    const { unmount } = render(
      createElement(
        ConfigProvider,
        { theme: createAppearanceTheme('light', DEFAULT_BLUE, 'standard') },
        createElement(Typography.Title, { level: 1 }, 'Heading 1'),
        createElement(Typography.Title, { level: 5 }, 'Heading 5'),
      ),
    );
    const css = Array.from(document.querySelectorAll('style')).map(node => node.textContent ?? '').join('\n');
    expect(css).toContain(`line-height:${42 / 34}`);
    expect(css).toContain(`line-height:${22 / 14}`);
    unmount();
  });

  it('defaults to the standard level when no scale is provided', () => {
    expect(createAppearanceTheme('light', DEFAULT_BLUE).token?.fontSize).toBe(13);
  });
});

describe('shouldThinScrollbars', () => {
  const UA = {
    winChrome: 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/144.0.0.0 Safari/537.36',
    winEdge: 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/144.0.0.0 Safari/537.36 Edg/144.0.0.0',
    winFirefox: 'Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:133.0) Gecko/20100101 Firefox/133.0',
    macChrome: 'Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/144.0.0.0 Safari/537.36',
    linuxChrome: 'Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/144.0.0.0 Safari/537.36',
  };
  it('marks Windows non-Edge browsers only', () => {
    expect(shouldThinScrollbars(UA.winChrome)).toBe(true);
    expect(shouldThinScrollbars(UA.winFirefox)).toBe(true);
    expect(shouldThinScrollbars(UA.winEdge)).toBe(false);
    expect(shouldThinScrollbars(UA.macChrome)).toBe(false);
    expect(shouldThinScrollbars(UA.linuxChrome)).toBe(false);
    expect(shouldThinScrollbars('')).toBe(false);
  });
});

it('exposes a mode-specific scrollbar thumb token', () => {
  expect(getAppearanceVariables('dark', DEFAULT_BLUE)['--aw-scrollbar-thumb']).toBe('#6b7884');
  expect(getAppearanceVariables('light', DEFAULT_BLUE)['--aw-scrollbar-thumb']).toBe('#a8a8a8');
  // 回归：滑块色不得回退到 border 色
  expect(getAppearanceVariables('light', DEFAULT_BLUE)['--aw-scrollbar-thumb']).not.toBe(getAppearanceVariables('light', DEFAULT_BLUE)['--aw-border']);
});
