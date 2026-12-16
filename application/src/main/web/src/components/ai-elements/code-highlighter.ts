import type { HighlighterCore, LanguageRegistration, TokensResult } from "shiki/core";
import { createHighlighterCore } from "shiki/core";
import { createJavaScriptRegexEngine } from "shiki/engine/javascript";
import type { CodeHighlighterPlugin } from "streamdown/core";

// Streamdown's code plugin, limited to the languages agent answers use, so the build ships a few
// grammars instead of every grammar Shiki has. A code block in another language shows as plain
// text.

const THEME = "github-dark-default";

type Grammar = () => Promise<{ default: LanguageRegistration[] }>;

const GRAMMARS: Record<string, Grammar> = {
  sql: () => import("shiki/langs/sql.mjs"),
  json: () => import("shiki/langs/json.mjs"),
  shellscript: () => import("shiki/langs/shellscript.mjs"),
  yaml: () => import("shiki/langs/yaml.mjs"),
};

const ALIASES: Record<string, string> = {
  bash: "shellscript",
  console: "shellscript",
  sh: "shellscript",
  shell: "shellscript",
  zsh: "shellscript",
  yml: "yaml",
};

function grammarName(language: string): string | null {
  const name = language.trim().toLowerCase();
  const resolved = ALIASES[name] ?? name;
  return resolved in GRAMMARS ? resolved : null;
}

let highlighter: Promise<HighlighterCore> | null = null;
const cache = new Map<string, TokensResult>();

function load(): Promise<HighlighterCore> {
  highlighter ??= createHighlighterCore({
    themes: [import("shiki/themes/github-dark-default.mjs")],
    langs: Object.values(GRAMMARS).map((grammar) => grammar()),
    engine: createJavaScriptRegexEngine({ forgiving: true }),
  });
  return highlighter;
}

export const codeHighlighter: CodeHighlighterPlugin = {
  name: "shiki",
  type: "code-highlighter",
  supportsLanguage: (language) => grammarName(language) !== null,
  // Streamdown's type lists Shiki's bundled names; these few are among them.
  getSupportedLanguages: () =>
    Object.keys(GRAMMARS) as ReturnType<CodeHighlighterPlugin["getSupportedLanguages"]>,
  getThemes: () => [THEME, THEME],
  highlight({ code, language }, callback) {
    const lang = grammarName(language);
    if (!lang) return null;
    const key = `${lang}\n${code}`;
    const cached = cache.get(key);
    if (cached) return cached;
    load()
      .then((loaded) => {
        const result = loaded.codeToTokens(code, {
          lang,
          themes: { light: THEME, dark: THEME },
        });
        cache.set(key, result);
        callback?.(result);
      })
      .catch(() => {
        // Without highlighting the block stays plain text.
      });
    return null;
  },
};
