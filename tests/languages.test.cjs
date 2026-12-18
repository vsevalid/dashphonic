const test = require('node:test');
const assert = require('node:assert/strict');
const { readFileSync } = require('node:fs');
const { select, translations } = require('../app/src/main/assets/panel-languages.js');
const panel = readFileSync('app/src/main/assets/panel.html', 'utf8');

test('language selection cycles through all four locales and falls back to Russian', () => {
  let language = select('unknown');
  for (const [code, name, locale] of [
    ['ru', 'Русский', 'ru-RU'], ['en', 'English', 'en-GB'],
    ['uk', 'Українська', 'uk-UA'], ['ro', 'Română', 'ro-RO']
  ]) {
    assert.equal(language.lang, code);
    assert.equal(language.name, name);
    assert.equal(language.locale, locale);
    language = select(language.next);
  }
  assert.equal(language.lang, 'ru');
});

test('static labels, accessibility attributes and dynamic messages have translations', () => {
  const markup = panel.split('<body')[1].split('<script>')[0];
  const strings = [
    ...Array.from(markup.matchAll(/(?:aria-label|placeholder)="([^"]+)"/g), match => match[1]),
    ...Array.from(markup.matchAll(/>([^<>]+)</g), match => match[1].trim()),
    ...Array.from(panel.matchAll(/\b(?:tr|weatherStatus)\("([^"]+)"/g), match => match[1])
  ].filter(text => /[а-яё]/i.test(text));
  assert.ok(strings.length > 100);
  for (const text of strings) {
    for (const lang of ['en', 'uk', 'ro']) {
      assert.ok(translations[text]?.[lang]?.trim(), lang + ' / ' + text);
    }
  }
});

test('localization preserves unknown text and does not observe incoming track and device names', () => {
  for (const code of ['ru', 'en', 'uk', 'ro']) {
    const { tr } = select(code);
    assert.equal(tr('Ólafur • 2026'), 'Ólafur • 2026');
    assert.equal(tr('constructor'), 'constructor');
  }
  assert.equal(select('uk').tr('Пауза при заднем ходе'), 'Пауза під час руху назад');
  assert.equal(select('ro').tr('Пауза при заднем ходе'), 'Pauză în marșarier');
  assert.doesNotMatch(panel, /new MutationObserver\([^;]*translateNode/);
});
