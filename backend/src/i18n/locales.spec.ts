import {
  DEFAULT_LOCALE,
  getErrorMessage,
  isRtlLocale,
  isSupportedLocale,
  normalizeLocale,
  NotificationTemplateKey,
  ErrorTemplateKey,
  renderNotification,
  resolveAcceptLanguage,
  SUPPORTED_LOCALES,
} from './locales';

const ALL_NOTIFICATION_KEYS: NotificationTemplateKey[] = [
  'group_added',
  'private_message',
  'group_message',
  'incoming_call_audio',
  'incoming_call_video',
  'group_call',
];

const ALL_ERROR_KEYS: ErrorTemplateKey[] = [
  'internal_error',
  'validation_failed',
  'unique_conflict',
  'not_found',
  'foreign_key_invalid',
  'unauthorized',
  'forbidden',
  'too_many_requests',
];

describe('backend i18n locales', () => {
  it('supports exactly the 15 required language codes', () => {
    expect(SUPPORTED_LOCALES).toHaveLength(15);
    expect(SUPPORTED_LOCALES).toEqual([
      'en',
      'fa',
      'zh-Hans',
      'zh-Hant',
      'hi',
      'de',
      'fr',
      'it',
      'es',
      'ar',
      'pt',
      'ja',
      'ko',
      'ru',
      'tr',
    ]);
  });

  it('normalizes BCP-47 tags and falls back safely to en', () => {
    expect(normalizeLocale('fa-IR')).toBe('fa');
    expect(normalizeLocale('ar_SA')).toBe('ar');
    expect(normalizeLocale('zh-CN')).toBe('zh-Hans');
    expect(normalizeLocale('zh-SG')).toBe('zh-Hans');
    expect(normalizeLocale('zh-TW')).toBe('zh-Hant');
    expect(normalizeLocale('zh-HK')).toBe('zh-Hant');
    expect(normalizeLocale('zh-Hant-MO')).toBe('zh-Hant');
    expect(normalizeLocale('pt-BR')).toBe('pt');
    expect(normalizeLocale('de-AT')).toBe('de');
    expect(normalizeLocale('xx-YY')).toBe(DEFAULT_LOCALE);
    expect(normalizeLocale('')).toBe(DEFAULT_LOCALE);
    expect(normalizeLocale(null)).toBe(DEFAULT_LOCALE);
    expect(isSupportedLocale('fa')).toBe(true);
    expect(isSupportedLocale('klingon')).toBe(false);
  });

  it('resolves Accept-Language headers with q-values', () => {
    expect(resolveAcceptLanguage('fa-IR,fa;q=0.9,en;q=0.8')).toBe('fa');
    expect(resolveAcceptLanguage('xx-YY, de-DE;q=0.7, fr;q=0.9')).toBe('fr');
    expect(resolveAcceptLanguage('zh-TW,en;q=0.5')).toBe('zh-Hant');
    expect(resolveAcceptLanguage('zh-CN;q=0.8,ja;q=0.9')).toBe('ja');
    expect(resolveAcceptLanguage(undefined)).toBe('en');
    expect(resolveAcceptLanguage('zz;q=1.0')).toBe('en');
  });

  it('marks only fa and ar as RTL', () => {
    for (const locale of SUPPORTED_LOCALES) {
      expect(isRtlLocale(locale)).toBe(locale === 'fa' || locale === 'ar');
    }
  });

  it('renders non-empty notification templates for all 15 locales and preserves raw chat preview', () => {
    const rawUserMessage = 'Salam! Meet at park 7am 🏃';
    for (const locale of SUPPORTED_LOCALES) {
      for (const key of ALL_NOTIFICATION_KEYS) {
        const rendered = renderNotification(locale, key, {
          groupTitle: 'Morning Runners',
          senderName: 'Sara',
          callerName: 'Ali',
          preview: rawUserMessage,
        });
        expect(rendered.title.trim().length).toBeGreaterThan(0);
        expect(rendered.body.trim().length).toBeGreaterThan(0);
        if (key === 'private_message' || key === 'group_message') {
          expect(rendered.body).toContain(rawUserMessage);
        }
      }
    }
  });

  it('provides non-empty localized error messages for all 15 locales', () => {
    for (const locale of SUPPORTED_LOCALES) {
      for (const key of ALL_ERROR_KEYS) {
        expect(getErrorMessage(locale, key).trim().length).toBeGreaterThan(0);
      }
    }
  });

  it('maintains terminology hygiene in Persian and Arabic notification templates', () => {
    const faAdded = renderNotification('fa', 'group_added', { groupTitle: 'صبحانه' });
    expect(faAdded.title).toContain('اضافه شدید');
    const faCall = renderNotification('fa', 'group_call', { groupTitle: 'صبحانه', callerName: 'سارا' });
    expect(faCall.body).toContain('آغاز کرد');

    for (const key of ALL_NOTIFICATION_KEYS) {
      const faOut = renderNotification('fa', key, {
        groupTitle: 'گروه',
        senderName: 'سارا',
        callerName: 'علی',
        preview: 'سلام',
      });
      for (const forbidden of ['اسپرینت', 'لیدربورد', 'فرندلی', 'لایو ریس']) {
        expect(faOut.title).not.toContain(forbidden);
        expect(faOut.body).not.toContain(forbidden);
      }
    }

    const arVideo = renderNotification('ar', 'incoming_call_video', { callerName: 'أحمد' });
    expect(arVideo.title).toBe('مكالمة فيديو واردة');
  });
});
