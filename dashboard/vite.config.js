import { defineConfig } from 'vite';

// PostCSS plugin to polyfill CSS Flexbox `gap` for Chromium 80 (Android 6 WebView).
function flexGapPolyfill() {
  return {
    postcssPlugin: 'flex-gap-polyfill',
    Rule(rule) {
      let isGrid = false;
      let isFlex = false;
      let isColumn = false;
      let isRow = false;
      let isWrap = false;
      let gapDecl = null;
      rule.walkDecls((decl) => {
        if (decl.prop === 'display' && (decl.value === 'grid' || decl.value === 'inline-grid')) isGrid = true;
        if (decl.prop === 'display' && (decl.value === 'flex' || decl.value === 'inline-flex')) isFlex = true;
        if (decl.prop === 'flex-direction' && decl.value.startsWith('column')) isColumn = true;
        if (decl.prop === 'flex-direction' && decl.value.startsWith('row')) isRow = true;
        if (decl.prop === 'flex-wrap' && decl.value === 'wrap') isWrap = true;
        if (decl.prop === 'gap') gapDecl = decl;
      });
      if (isGrid || !gapDecl || (!isFlex && !isColumn && !isRow)) return;

      const parts = gapDecl.value.trim().split(/\s+/);
      const rowGap = parts[0];
      const colGap = parts[1] || parts[0];
      gapDecl.remove();

      if (isWrap) {
        const childRule = rule.clone({
          selector: rule.selector.split(',').map((s) => `${s.trim()} > *`).join(', '),
          nodes: [],
        });
        childRule.append({ prop: 'margin-right', value: colGap });
        childRule.append({ prop: 'margin-bottom', value: rowGap });
        rule.after(childRule);
      } else {
        const childRule = rule.clone({
          selector: rule.selector.split(',').map((s) => `${s.trim()} > * + *`).join(', '),
          nodes: [],
        });
        if (isColumn) {
          childRule.append({ prop: 'margin-top', value: rowGap });
          childRule.append({ prop: 'margin-left', value: '0' });
        } else {
          childRule.append({ prop: 'margin-left', value: colGap });
          childRule.append({ prop: 'margin-top', value: '0' });
        }
        rule.after(childRule);
      }
    },
  };
}
flexGapPolyfill.postcss = true;

// Chromium 80 <button> elements misalign SVG children with `display: grid; place-items: center;`.
// Convert single-cell `place-items: center` grids to flex centering.
function gridCenterToFlex() {
  return {
    postcssPlugin: 'grid-center-to-flex',
    Rule(rule) {
      let displayDecl = null;
      let placeDecl = null;
      let hasTemplate = false;
      rule.walkDecls((decl) => {
        if (decl.prop === 'display' && (decl.value === 'grid' || decl.value === 'inline-grid')) displayDecl = decl;
        if (decl.prop === 'place-items' && decl.value === 'center') placeDecl = decl;
        if (decl.prop === 'grid-template-columns' || decl.prop === 'grid-template-rows') hasTemplate = true;
      });
      if (!displayDecl || !placeDecl || hasTemplate) return;
      displayDecl.value = displayDecl.value === 'inline-grid' ? 'inline-flex' : 'flex';
      placeDecl.replaceWith(
        { prop: 'align-items', value: 'center' },
        { prop: 'justify-content', value: 'center' }
      );
    },
  };
}
gridCenterToFlex.postcss = true;

export default defineConfig({
  css: {
    postcss: {
      plugins: [flexGapPolyfill(), gridCenterToFlex()],
    },
  },
  build: {
    target: 'chrome80',
    cssTarget: 'chrome61',
  },
  server: { host: true },
});
