export type EditorMode = 'markdown' | 'richText';

export interface DraftPost {
  title?: string;
  markdown?: string;
  content?: string;
  summary?: string;
  category?: string;
  labels?: (string | { name: string })[];
  cover?: string;
  uri?: string;
  copyright?: string;
  status?: string;
  createAt?: string | null;
  password?: string;
}

export interface ArticleDraft {
  version: 1;
  id: string;
  articleId?: string;
  mode: EditorMode;
  savedAt: number;
  post: DraftPost;
}

const prefix = 'today-blog:article-drafts:site:';
const key = (id: string) => prefix + id;
const textFields = ['title', 'markdown', 'content', 'summary', 'category', 'cover', 'uri', 'copyright', 'status', 'password', 'createAt'] as const;

export function draftPost(value: DraftPost): DraftPost {
  const post: DraftPost = {};
  for (const field of textFields) {
    if (value[field] !== undefined) {
      post[field] = value[field];
    }
  }
  if (value.labels !== undefined) {
    post.labels = value.labels?.map(label => typeof label === 'string' ? label : label.name);
  }
  return post;
}

export function newDraftId() {
  return Array.from(crypto.getRandomValues(new Uint32Array(4)), value => value.toString(16).padStart(8, '0')).join('');
}

function decode(raw: string, id: string): ArticleDraft {
  const draft = JSON.parse(raw);
  if (!draft || draft.version !== 1 || draft.id !== id || !Number.isFinite(draft.savedAt)
      || !['markdown', 'richText'].includes(draft.mode) || !draft.post || typeof draft.post !== 'object'
      || Array.isArray(draft.post) || (draft.articleId !== undefined && typeof draft.articleId !== 'string')) {
    throw new Error('Invalid or unsupported article draft');
  }
  for (const field of textFields) {
    if (draft.post[field] != null && typeof draft.post[field] !== 'string') {
      throw new Error('Invalid draft field');
    }
  }
  if (draft.post.labels != null && (!Array.isArray(draft.post.labels) || !draft.post.labels.every(label =>
    typeof label === 'string' || (label && typeof label.name === 'string')))) {
    throw new Error('Invalid draft labels');
  }
  return { ...draft, post: draftPost(draft.post) };
}

export function readDraft(id: string): ArticleDraft | undefined {
  const raw = localStorage.getItem(key(id));
  return raw === null ? undefined : decode(raw, id);
}

export function saveDraft(draft: ArticleDraft) {
  localStorage.setItem(key(draft.id), JSON.stringify(draft));
}

export function deleteDraft(id: string) {
  localStorage.removeItem(key(id));
}

// Individual records also serve as the index, avoiding partially written indexes and cross-tab lost updates.
export function listDrafts() {
  const drafts: ArticleDraft[] = [];
  let damaged = false;
  for (let i = 0; i < localStorage.length; i++) {
    const name = localStorage.key(i);
    if (name?.startsWith(prefix)) {
      try {
        const draft = readDraft(name.slice(prefix.length));
        if (draft) {
          drafts.push(draft);
        }
      }
      catch {
        damaged = true;
      }
    }
  }
  return { drafts: drafts.sort((a, b) => b.savedAt - a.savedAt), damaged };
}

export function articleEditorPath(articleId?: string) {
  return articleId ? `/articles/${encodeURIComponent(articleId)}/modify` : '/articles/write';
}

export function draftUrl(draft: Pick<ArticleDraft, 'id' | 'articleId' | 'mode'>) {
  const search = new URLSearchParams({ draft: draft.id, mode: draft.mode });
  return `${articleEditorPath(draft.articleId)}?${search}`;
}

// Account-scoped drafts and older editor caches are only imported on confirmation.
export function importLegacyDrafts() {
  const sources: Array<{ key: string; id?: string }> = [];
  for (let i = 0; i < localStorage.length; i++) {
    const name = localStorage.key(i);
    if (name && /^article_(write_(md|rich)|modify_(md|rich)_\d+)$/.test(name)) {
      sources.push({ key: name });
    }
    else if (name) {
      const match = /^today-blog:article-drafts:\d+:(.+)$/.exec(name);
      if (match) {
        sources.push({ key: name, id: match[1] });
      }
    }
  }
  let failed = false;
  for (const { key: name, id = `legacy-${name}` } of sources) {
    try {
      const raw = localStorage.getItem(name);
      if (raw === null) {
        continue;
      }
      const draft = name.startsWith('article_') ? decode(JSON.stringify({
        version: 1, id, savedAt: Date.now(), post: JSON.parse(raw),
        mode: name.includes('_rich') ? 'richText' : 'markdown',
        articleId: name.startsWith('article_modify_') ? name.split('_').pop() : undefined,
      }), id) : decode(raw, id);
      const existing = readDraft(id);
      if (!existing) {
        saveDraft(draft);
      }
      else if (existing.mode !== draft.mode || existing.articleId !== draft.articleId
          || JSON.stringify(existing.post) !== JSON.stringify(draft.post)) {
        throw new Error('Legacy draft already imported and changed');
      }
      if (localStorage.getItem(name) !== raw) {
        throw new Error('Legacy draft changed during import');
      }
      localStorage.removeItem(name);
    }
    catch {
      failed = true;
    }
  }
  return !failed;
}
