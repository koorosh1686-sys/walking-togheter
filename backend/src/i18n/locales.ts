export const SUPPORTED_LOCALES = [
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
] as const;

export type SupportedLocale = (typeof SUPPORTED_LOCALES)[number];

export const DEFAULT_LOCALE: SupportedLocale = 'en';

export const RTL_LOCALES: ReadonlySet<SupportedLocale> = new Set(['fa', 'ar']);

export function isSupportedLocale(value: unknown): value is SupportedLocale {
  return (
    typeof value === 'string' &&
    (SUPPORTED_LOCALES as readonly string[]).includes(value)
  );
}

/**
 * Normalizes a BCP-47 tag (e.g. "zh-CN", "zh_TW", "fa-IR", "pt-BR") into one
 * of our 15 canonical supported locale codes, falling back to English ("en").
 */
export function normalizeLocale(raw?: string | null): SupportedLocale {
  if (!raw || typeof raw !== 'string') return DEFAULT_LOCALE;
  const cleaned = raw.trim().replace(/_/g, '-');
  if (!cleaned) return DEFAULT_LOCALE;

  // Exact case-insensitive match against canonical codes
  const exact = SUPPORTED_LOCALES.find(
    (code) => code.toLowerCase() === cleaned.toLowerCase(),
  );
  if (exact) return exact;

  const lower = cleaned.toLowerCase();

  // Chinese script/region mapping
  if (lower.startsWith('zh')) {
    if (
      lower.includes('hant') ||
      lower.includes('-tw') ||
      lower.includes('-hk') ||
      lower.includes('-mo')
    ) {
      return 'zh-Hant';
    }
    return 'zh-Hans';
  }

  // Match base language code
  const base = lower.split('-')[0];
  const baseMatch = SUPPORTED_LOCALES.find((code) => code === base);
  if (baseMatch) return baseMatch;

  return DEFAULT_LOCALE;
}

/**
 * Resolves an HTTP Accept-Language header (respecting q-values) to the best
 * matching SupportedLocale, falling back to DEFAULT_LOCALE ("en").
 */
export function resolveAcceptLanguage(header?: string | string[] | null): SupportedLocale {
  const raw = Array.isArray(header) ? header.join(',') : header;
  if (!raw || typeof raw !== 'string') return DEFAULT_LOCALE;

  const candidates = raw
    .split(',')
    .map((part, index) => {
      const [tagPart, ...params] = part.trim().split(';');
      const tag = tagPart?.trim() ?? '';
      let q = 1.0;
      for (const param of params) {
        const [k, v] = param.trim().split('=');
        if (k === 'q' && v !== undefined) {
          const parsed = Number.parseFloat(v);
          if (!Number.isNaN(parsed)) q = parsed;
        }
      }
      return { tag, q, index };
    })
    .filter((entry) => entry.tag.length > 0 && entry.q > 0)
    .sort((a, b) => (b.q !== a.q ? b.q - a.q : a.index - b.index));

  for (const candidate of candidates) {
    if (candidate.tag === '*') return DEFAULT_LOCALE;
    const lower = candidate.tag.toLowerCase().replace(/_/g, '-');
    // Check if tag maps meaningfully (avoid returning default for unknown tag before checking next candidate)
    if (lower.startsWith('zh')) return normalizeLocale(lower);
    const base = lower.split('-')[0];
    if (isSupportedLocale(base)) return base;
  }

  return DEFAULT_LOCALE;
}

export function isRtlLocale(locale: SupportedLocale): boolean {
  return RTL_LOCALES.has(locale);
}

export type NotificationTemplateKey =
  | 'group_added'
  | 'private_message'
  | 'group_message'
  | 'incoming_call_audio'
  | 'incoming_call_video'
  | 'group_call';

export type ErrorTemplateKey =
  | 'internal_error'
  | 'validation_failed'
  | 'unique_conflict'
  | 'not_found'
  | 'foreign_key_invalid'
  | 'unauthorized'
  | 'forbidden'
  | 'too_many_requests';

interface NotificationTemplate {
  title: (p: Record<string, string>) => string;
  body: (p: Record<string, string>) => string;
}

type NotificationBundle = Record<NotificationTemplateKey, NotificationTemplate>;
type ErrorBundle = Record<ErrorTemplateKey, string>;

const NOTIFICATION_TEMPLATES: Record<SupportedLocale, NotificationBundle> = {
  en: {
    group_added: {
      title: (p) => `Added to ${p.groupTitle || 'Group'}`,
      body: () => 'You were added to a new Walking Together group.',
    },
    private_message: {
      title: (p) => p.senderName || 'New message',
      body: (p) => p.preview || '',
    },
    group_message: {
      title: (p) => p.groupTitle || 'Group message',
      body: (p) => `${p.senderName || ''}: ${p.preview || ''}`,
    },
    incoming_call_audio: {
      title: () => 'Incoming audio call',
      body: (p) => `${p.callerName || ''} is calling you on Walking Together.`,
    },
    incoming_call_video: {
      title: () => 'Incoming video call',
      body: (p) => `${p.callerName || ''} is calling you on Walking Together.`,
    },
    group_call: {
      title: (p) => `${p.groupTitle || 'Group'} call`,
      body: (p) => `${p.callerName || ''} started a call in Walking Together.`,
    },
  },
  fa: {
    group_added: {
      title: (p) => `به ${p.groupTitle || 'گروه'} اضافه شدید`,
      body: () => 'شما به یک گروه جدید در Walking Together اضافه شدید.',
    },
    private_message: {
      title: (p) => p.senderName || 'پیام جدید',
      body: (p) => p.preview || '',
    },
    group_message: {
      title: (p) => p.groupTitle || 'پیام گروهی',
      body: (p) => `${p.senderName || ''}: ${p.preview || ''}`,
    },
    incoming_call_audio: {
      title: () => 'تماس صوتی ورودی',
      body: (p) => `${p.callerName || ''} در Walking Together با شما تماس می‌گیرد.`,
    },
    incoming_call_video: {
      title: () => 'تماس تصویری ورودی',
      body: (p) => `${p.callerName || ''} در Walking Together با شما تماس می‌گیرد.`,
    },
    group_call: {
      title: (p) => `تماس گروهی ${p.groupTitle || ''}`.trim(),
      body: (p) => `${p.callerName || ''} یک تماس در Walking Together آغاز کرد.`,
    },
  },
  'zh-Hans': {
    group_added: {
      title: (p) => `已加入 ${p.groupTitle || '群组'}`,
      body: () => '您已被添加到一个新的 Walking Together 群组。',
    },
    private_message: {
      title: (p) => p.senderName || '新消息',
      body: (p) => p.preview || '',
    },
    group_message: {
      title: (p) => p.groupTitle || '群组消息',
      body: (p) => `${p.senderName || ''}：${p.preview || ''}`,
    },
    incoming_call_audio: {
      title: () => '语音来电',
      body: (p) => `${p.callerName || ''} 正在通过 Walking Together 呼叫您。`,
    },
    incoming_call_video: {
      title: () => '视频来电',
      body: (p) => `${p.callerName || ''} 正在通过 Walking Together 呼叫您。`,
    },
    group_call: {
      title: (p) => `${p.groupTitle || '群组'}通话`,
      body: (p) => `${p.callerName || ''} 在 Walking Together 发起了通话。`,
    },
  },
  'zh-Hant': {
    group_added: {
      title: (p) => `已加入 ${p.groupTitle || '群組'}`,
      body: () => '您已被新增至新的 Walking Together 群組。',
    },
    private_message: {
      title: (p) => p.senderName || '新訊息',
      body: (p) => p.preview || '',
    },
    group_message: {
      title: (p) => p.groupTitle || '群組訊息',
      body: (p) => `${p.senderName || ''}：${p.preview || ''}`,
    },
    incoming_call_audio: {
      title: () => '語音來電',
      body: (p) => `${p.callerName || ''} 正在透過 Walking Together 呼叫您。`,
    },
    incoming_call_video: {
      title: () => '視訊來電',
      body: (p) => `${p.callerName || ''} 正在透過 Walking Together 呼叫您。`,
    },
    group_call: {
      title: (p) => `${p.groupTitle || '群組'}通話`,
      body: (p) => `${p.callerName || ''} 在 Walking Together 發起了通話。`,
    },
  },
  hi: {
    group_added: {
      title: (p) => `${p.groupTitle || 'ग्रुप'} में जोड़े गए`,
      body: () => 'आपको एक नए Walking Together ग्रुप में जोड़ा गया है।',
    },
    private_message: {
      title: (p) => p.senderName || 'नया संदेश',
      body: (p) => p.preview || '',
    },
    group_message: {
      title: (p) => p.groupTitle || 'ग्रुप संदेश',
      body: (p) => `${p.senderName || ''}: ${p.preview || ''}`,
    },
    incoming_call_audio: {
      title: () => 'आने वाली ऑडियो कॉल',
      body: (p) => `${p.callerName || ''} Walking Together पर आपको कॉल कर रहे हैं।`,
    },
    incoming_call_video: {
      title: () => 'आने वाली वीडियो कॉल',
      body: (p) => `${p.callerName || ''} Walking Together पर आपको कॉल कर रहे हैं।`,
    },
    group_call: {
      title: (p) => `${p.groupTitle || 'ग्रुप'} कॉल`,
      body: (p) => `${p.callerName || ''} ने Walking Together पर कॉल शुरू की।`,
    },
  },
  de: {
    group_added: {
      title: (p) => `Zu ${p.groupTitle || 'Gruppe'} hinzugefügt`,
      body: () => 'Du wurdest zu einer neuen Walking Together Gruppe hinzugefügt.',
    },
    private_message: {
      title: (p) => p.senderName || 'Neue Nachricht',
      body: (p) => p.preview || '',
    },
    group_message: {
      title: (p) => p.groupTitle || 'Gruppennachricht',
      body: (p) => `${p.senderName || ''}: ${p.preview || ''}`,
    },
    incoming_call_audio: {
      title: () => 'Eingehender Audioanruf',
      body: (p) => `${p.callerName || ''} ruft dich auf Walking Together an.`,
    },
    incoming_call_video: {
      title: () => 'Eingehender Videoanruf',
      body: (p) => `${p.callerName || ''} ruft dich auf Walking Together an.`,
    },
    group_call: {
      title: (p) => `${p.groupTitle || 'Gruppen'}-Anruf`,
      body: (p) => `${p.callerName || ''} hat einen Anruf auf Walking Together gestartet.`,
    },
  },
  fr: {
    group_added: {
      title: (p) => `Ajouté à ${p.groupTitle || 'un groupe'}`,
      body: () => 'Vous avez été ajouté à un nouveau groupe Walking Together.',
    },
    private_message: {
      title: (p) => p.senderName || 'Nouveau message',
      body: (p) => p.preview || '',
    },
    group_message: {
      title: (p) => p.groupTitle || 'Message de groupe',
      body: (p) => `${p.senderName || ''} : ${p.preview || ''}`,
    },
    incoming_call_audio: {
      title: () => 'Appel audio entrant',
      body: (p) => `${p.callerName || ''} vous appelle sur Walking Together.`,
    },
    incoming_call_video: {
      title: () => 'Appel vidéo entrant',
      body: (p) => `${p.callerName || ''} vous appelle sur Walking Together.`,
    },
    group_call: {
      title: (p) => `Appel de groupe ${p.groupTitle || ''}`.trim(),
      body: (p) => `${p.callerName || ''} a lancé un appel sur Walking Together.`,
    },
  },
  it: {
    group_added: {
      title: (p) => `Aggiunto a ${p.groupTitle || 'un gruppo'}`,
      body: () => 'Sei stato aggiunto a un nuovo gruppo Walking Together.',
    },
    private_message: {
      title: (p) => p.senderName || 'Nuovo messaggio',
      body: (p) => p.preview || '',
    },
    group_message: {
      title: (p) => p.groupTitle || 'Messaggio di gruppo',
      body: (p) => `${p.senderName || ''}: ${p.preview || ''}`,
    },
    incoming_call_audio: {
      title: () => 'Chiamata audio in arrivo',
      body: (p) => `${p.callerName || ''} ti sta chiamando su Walking Together.`,
    },
    incoming_call_video: {
      title: () => 'Videochiamata in arrivo',
      body: (p) => `${p.callerName || ''} ti sta chiamando su Walking Together.`,
    },
    group_call: {
      title: (p) => `Chiamata di gruppo ${p.groupTitle || ''}`.trim(),
      body: (p) => `${p.callerName || ''} ha avviato una chiamata su Walking Together.`,
    },
  },
  es: {
    group_added: {
      title: (p) => `Añadido a ${p.groupTitle || 'un grupo'}`,
      body: () => 'Te añadieron a un nuevo grupo de Walking Together.',
    },
    private_message: {
      title: (p) => p.senderName || 'Nuevo mensaje',
      body: (p) => p.preview || '',
    },
    group_message: {
      title: (p) => p.groupTitle || 'Mensaje de grupo',
      body: (p) => `${p.senderName || ''}: ${p.preview || ''}`,
    },
    incoming_call_audio: {
      title: () => 'Llamada de audio entrante',
      body: (p) => `${p.callerName || ''} te está llamando en Walking Together.`,
    },
    incoming_call_video: {
      title: () => 'Videollamada entrante',
      body: (p) => `${p.callerName || ''} te está llamando en Walking Together.`,
    },
    group_call: {
      title: (p) => `Llamada de ${p.groupTitle || 'grupo'}`,
      body: (p) => `${p.callerName || ''} inició una llamada en Walking Together.`,
    },
  },
  ar: {
    group_added: {
      title: (p) => `تمت إضافتك إلى ${p.groupTitle || 'مجموعة'}`,
      body: () => 'تمت إضافتك إلى مجموعة جديدة في Walking Together.',
    },
    private_message: {
      title: (p) => p.senderName || 'رسالة جديدة',
      body: (p) => p.preview || '',
    },
    group_message: {
      title: (p) => p.groupTitle || 'رسالة جماعية',
      body: (p) => `${p.senderName || ''}: ${p.preview || ''}`,
    },
    incoming_call_audio: {
      title: () => 'مكالمة صوتية واردة',
      body: (p) => `${p.callerName || ''} يتصل بك على Walking Together.`,
    },
    incoming_call_video: {
      title: () => 'مكالمة فيديو واردة',
      body: (p) => `${p.callerName || ''} يتصل بك على Walking Together.`,
    },
    group_call: {
      title: (p) => `مكالمة جماعية ${p.groupTitle || ''}`.trim(),
      body: (p) => `${p.callerName || ''} بدأ مكالمة على Walking Together.`,
    },
  },
  pt: {
    group_added: {
      title: (p) => `Adicionado a ${p.groupTitle || 'um grupo'}`,
      body: () => 'Você foi adicionado a um novo grupo do Walking Together.',
    },
    private_message: {
      title: (p) => p.senderName || 'Nova mensagem',
      body: (p) => p.preview || '',
    },
    group_message: {
      title: (p) => p.groupTitle || 'Mensagem de grupo',
      body: (p) => `${p.senderName || ''}: ${p.preview || ''}`,
    },
    incoming_call_audio: {
      title: () => 'Chamada de áudio recebida',
      body: (p) => `${p.callerName || ''} está ligando para você no Walking Together.`,
    },
    incoming_call_video: {
      title: () => 'Chamada de vídeo recebida',
      body: (p) => `${p.callerName || ''} está ligando para você no Walking Together.`,
    },
    group_call: {
      title: (p) => `Chamada em ${p.groupTitle || 'grupo'}`,
      body: (p) => `${p.callerName || ''} iniciou uma chamada no Walking Together.`,
    },
  },
  ja: {
    group_added: {
      title: (p) => `${p.groupTitle || 'グループ'}に追加されました`,
      body: () => '新しい Walking Together グループに追加されました。',
    },
    private_message: {
      title: (p) => p.senderName || '新しいメッセージ',
      body: (p) => p.preview || '',
    },
    group_message: {
      title: (p) => p.groupTitle || 'グループメッセージ',
      body: (p) => `${p.senderName || ''}: ${p.preview || ''}`,
    },
    incoming_call_audio: {
      title: () => '音声着信',
      body: (p) => `${p.callerName || ''} が Walking Together で発信しています。`,
    },
    incoming_call_video: {
      title: () => 'ビデオ着信',
      body: (p) => `${p.callerName || ''} が Walking Together で発信しています。`,
    },
    group_call: {
      title: (p) => `${p.groupTitle || 'グループ'}通話`,
      body: (p) => `${p.callerName || ''} が Walking Together で通話を開始しました。`,
    },
  },
  ko: {
    group_added: {
      title: (p) => `${p.groupTitle || '그룹'}에 추가됨`,
      body: () => '새 Walking Together 그룹에 추가되었습니다.',
    },
    private_message: {
      title: (p) => p.senderName || '새 메시지',
      body: (p) => p.preview || '',
    },
    group_message: {
      title: (p) => p.groupTitle || '그룹 메시지',
      body: (p) => `${p.senderName || ''}: ${p.preview || ''}`,
    },
    incoming_call_audio: {
      title: () => '음성 통화 수신',
      body: (p) => `${p.callerName || ''}님이 Walking Together에서 전화를 걸고 있습니다.`,
    },
    incoming_call_video: {
      title: () => '영상 통화 수신',
      body: (p) => `${p.callerName || ''}님이 Walking Together에서 전화를 걸고 있습니다.`,
    },
    group_call: {
      title: (p) => `${p.groupTitle || '그룹'} 통화`,
      body: (p) => `${p.callerName || ''}님이 Walking Together에서 통화를 시작했습니다.`,
    },
  },
  ru: {
    group_added: {
      title: (p) => `Вы добавлены в ${p.groupTitle || 'группу'}`,
      body: () => 'Вас добавили в новую группу Walking Together.',
    },
    private_message: {
      title: (p) => p.senderName || 'Новое сообщение',
      body: (p) => p.preview || '',
    },
    group_message: {
      title: (p) => p.groupTitle || 'Групповое сообщение',
      body: (p) => `${p.senderName || ''}: ${p.preview || ''}`,
    },
    incoming_call_audio: {
      title: () => 'Входящий аудиозвонок',
      body: (p) => `${p.callerName || ''} звонит вам в Walking Together.`,
    },
    incoming_call_video: {
      title: () => 'Входящий видеозвонок',
      body: (p) => `${p.callerName || ''} звонит вам в Walking Together.`,
    },
    group_call: {
      title: (p) => `Звонок в группе ${p.groupTitle || ''}`.trim(),
      body: (p) => `${p.callerName || ''} начал(а) звонок в Walking Together.`,
    },
  },
  tr: {
    group_added: {
      title: (p) => `${p.groupTitle || 'Gruba'} eklendiniz`,
      body: () => 'Yeni bir Walking Together grubuna eklendiniz.',
    },
    private_message: {
      title: (p) => p.senderName || 'Yeni mesaj',
      body: (p) => p.preview || '',
    },
    group_message: {
      title: (p) => p.groupTitle || 'Grup mesajı',
      body: (p) => `${p.senderName || ''}: ${p.preview || ''}`,
    },
    incoming_call_audio: {
      title: () => 'Gelen sesli arama',
      body: (p) => `${p.callerName || ''} sizi Walking Together üzerinden arıyor.`,
    },
    incoming_call_video: {
      title: () => 'Gelen görüntülü arama',
      body: (p) => `${p.callerName || ''} sizi Walking Together üzerinden arıyor.`,
    },
    group_call: {
      title: (p) => `${p.groupTitle || 'Grup'} araması`,
      body: (p) => `${p.callerName || ''} Walking Together üzerinden bir arama başlattı.`,
    },
  },
};

const ERROR_MESSAGES: Record<SupportedLocale, ErrorBundle> = {
  en: {
    internal_error: 'Internal server error',
    validation_failed: 'Validation failed',
    unique_conflict: 'A record with this unique value already exists.',
    not_found: 'Requested resource was not found.',
    foreign_key_invalid: 'Referenced record does not exist.',
    unauthorized: 'Authentication required.',
    forbidden: 'You do not have permission to perform this action.',
    too_many_requests: 'Too many requests. Please try again later.',
  },
  fa: {
    internal_error: 'خطای داخلی سرور',
    validation_failed: 'اطلاعات ارسالی نامعتبر است',
    unique_conflict: 'رکوردی با این مقدار یکتا از قبل وجود دارد.',
    not_found: 'منبع درخواستی یافت نشد.',
    foreign_key_invalid: 'رکورد ارجاع‌شده وجود ندارد.',
    unauthorized: 'احراز هویت الزامی است.',
    forbidden: 'شما مجوز انجام این عملیات را ندارید.',
    too_many_requests: 'تعداد درخواست‌ها زیاد است. لطفاً کمی بعد دوباره تلاش کنید.',
  },
  'zh-Hans': {
    internal_error: '服务器内部错误',
    validation_failed: '参数验证失败',
    unique_conflict: '具有该唯一值的记录已存在。',
    not_found: '未找到请求的资源。',
    foreign_key_invalid: '引用的记录不存在。',
    unauthorized: '需要身份验证。',
    forbidden: '您无权执行此操作。',
    too_many_requests: '请求过于频繁，请稍后再试。',
  },
  'zh-Hant': {
    internal_error: '伺服器內部錯誤',
    validation_failed: '參數驗證失敗',
    unique_conflict: '具有此唯一值的記錄已存在。',
    not_found: '找不到請求的資源。',
    foreign_key_invalid: '參照的記錄不存在。',
    unauthorized: '需要進行身分驗證。',
    forbidden: '您沒有權限執行此操作。',
    too_many_requests: '請求過於頻繁，請稍後再試。',
  },
  hi: {
    internal_error: 'आंतरिक सर्वर त्रुटि',
    validation_failed: 'सत्यापन विफल रहा',
    unique_conflict: 'इस अद्वितीय मान वाला रिकॉर्ड पहले से मौजूद है।',
    not_found: 'अनुरोधित संसाधन नहीं मिला।',
    foreign_key_invalid: 'संदर्भित रिकॉर्ड मौजूद नहीं है।',
    unauthorized: 'प्रमाणीकरण आवश्यक है।',
    forbidden: 'आपको यह कार्रवाई करने की अनुमति नहीं है।',
    too_many_requests: 'बहुत अधिक अनुरोध। कृपया बाद में पुनः प्रयास करें।',
  },
  de: {
    internal_error: 'Interner Serverfehler',
    validation_failed: 'Validierung fehlgeschlagen',
    unique_conflict: 'Ein Eintrag mit diesem eindeutigen Wert existiert bereits.',
    not_found: 'Die angeforderte Ressource wurde nicht gefunden.',
    foreign_key_invalid: 'Der referenzierte Eintrag existiert nicht.',
    unauthorized: 'Authentifizierung erforderlich.',
    forbidden: 'Sie haben keine Berechtigung für diese Aktion.',
    too_many_requests: 'Zu viele Anfragen. Bitte versuchen Sie es später erneut.',
  },
  fr: {
    internal_error: 'Erreur interne du serveur',
    validation_failed: 'Échec de la validation',
    unique_conflict: 'Un enregistrement avec cette valeur unique existe déjà.',
    not_found: 'La ressource demandée est introuvable.',
    foreign_key_invalid: "L'enregistrement référencé n'existe pas.",
    unauthorized: 'Authentification requise.',
    forbidden: "Vous n'avez pas la permission d'effectuer cette action.",
    too_many_requests: 'Trop de requêtes. Veuillez réessayer plus tard.',
  },
  it: {
    internal_error: 'Errore interno del server',
    validation_failed: 'Convalida non riuscita',
    unique_conflict: 'Esiste già un record con questo valore univoco.',
    not_found: 'Risorsa richiesta non trovata.',
    foreign_key_invalid: 'Il record di riferimento non esiste.',
    unauthorized: 'Autenticazione richiesta.',
    forbidden: 'Non hai il permesso di eseguire questa azione.',
    too_many_requests: 'Troppe richieste. Riprova più tardi.',
  },
  es: {
    internal_error: 'Error interno del servidor',
    validation_failed: 'La validación falló',
    unique_conflict: 'Ya existe un registro con este valor único.',
    not_found: 'No se encontró el recurso solicitado.',
    foreign_key_invalid: 'El registro referenciado no existe.',
    unauthorized: 'Se requiere autenticación.',
    forbidden: 'No tienes permiso para realizar esta acción.',
    too_many_requests: 'Demasiadas solicitudes. Inténtalo de nuevo más tarde.',
  },
  ar: {
    internal_error: 'خطأ داخلي في الخادم',
    validation_failed: 'فشل التحقق من صحة البيانات',
    unique_conflict: 'يوجد سجل بهذه القيمة الفريدة بالفعل.',
    not_found: 'المورد المطلوب غير موجود.',
    foreign_key_invalid: 'السجل المشار إليه غير موجود.',
    unauthorized: 'المصادقة مطلوبة.',
    forbidden: 'ليس لديك صلاحية لتنفيذ هذا الإجراء.',
    too_many_requests: 'طلبات كثيرة جدًا. يرجى المحاولة لاحقًا.',
  },
  pt: {
    internal_error: 'Erro interno do servidor',
    validation_failed: 'Falha na validação',
    unique_conflict: 'Já existe um registro com este valor único.',
    not_found: 'Recurso solicitado não encontrado.',
    foreign_key_invalid: 'O registro referenciado não existe.',
    unauthorized: 'Autenticação necessária.',
    forbidden: 'Você não tem permissão para realizar esta ação.',
    too_many_requests: 'Muitas solicitações. Tente novamente mais tarde.',
  },
  ja: {
    internal_error: 'サーバー内部エラー',
    validation_failed: '入力検証に失敗しました',
    unique_conflict: 'この一意の値を持つレコードは既に存在します。',
    not_found: '要求されたリソースが見つかりません。',
    foreign_key_invalid: '参照先のレコードが存在しません。',
    unauthorized: '認証が必要です。',
    forbidden: 'この操作を行う権限がありません。',
    too_many_requests: 'リクエストが多すぎます。しばらくしてから再試行してください。',
  },
  ko: {
    internal_error: '내부 서버 오류',
    validation_failed: '유효성 검사에 실패했습니다',
    unique_conflict: '이 고유 값을 가진 레코드가 이미 존재합니다.',
    not_found: '요청한 리소스를 찾을 수 없습니다.',
    foreign_key_invalid: '참조된 레코드가 존재하지 않습니다.',
    unauthorized: '인증이 필요합니다.',
    forbidden: '이 작업을 수행할 권한이 없습니다.',
    too_many_requests: '요청이 너무 많습니다. 잠시 후 다시 시도하세요.',
  },
  ru: {
    internal_error: 'Внутренняя ошибка сервера',
    validation_failed: 'Ошибка проверки данных',
    unique_conflict: 'Запись с таким уникальным значением уже существует.',
    not_found: 'Запрошенный ресурс не найден.',
    foreign_key_invalid: 'Указанная связанная запись не существует.',
    unauthorized: 'Требуется аутентификация.',
    forbidden: 'У вас нет прав для выполнения этого действия.',
    too_many_requests: 'Слишком много запросов. Повторите попытку позже.',
  },
  tr: {
    internal_error: 'Sunucu içi hata',
    validation_failed: 'Doğrulama başarısız oldu',
    unique_conflict: 'Bu benzersiz değere sahip bir kayıt zaten var.',
    not_found: 'İstenen kaynak bulunamadı.',
    foreign_key_invalid: 'Başvurulan kayıt mevcut değil.',
    unauthorized: 'Kimlik doğrulama gerekiyor.',
    forbidden: 'Bu işlemi gerçekleştirme izniniz yok.',
    too_many_requests: 'Çok fazla istek. Lütfen daha sonra tekrar deneyin.',
  },
};

export function renderNotification(
  localeInput: string | null | undefined,
  key: NotificationTemplateKey,
  params: Record<string, string> = {},
): { title: string; body: string } {
  const locale = normalizeLocale(localeInput);
  const template = NOTIFICATION_TEMPLATES[locale][key];
  return {
    title: template.title(params),
    body: template.body(params),
  };
}

export function getErrorMessage(
  localeInput: string | null | undefined,
  key: ErrorTemplateKey,
): string {
  const locale = normalizeLocale(localeInput);
  return ERROR_MESSAGES[locale][key];
}
