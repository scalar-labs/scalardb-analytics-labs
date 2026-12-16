// Screen text in the reader's chosen language: English unless the person chose Japanese. Catalog
// content is shown as recorded; only the screen's own words are translated here.

const ja = {
  "nav.home": "ホーム",
  "nav.catalog": "カタログ",
  "nav.review": "AI の提案",
  "nav.build": "構築タスク",
  "nav.query": "クエリ",
  "home.lead": "{domain} ドメインのカタログが今わかっていること",
  "home.overview": "カタログの概要",
  "home.byMachine": "AI が確定",
  "home.byHuman": "人が確定",
  "home.awaiting": "人の判断待ち",
  "home.missing": "まだ分からないこと",
  "home.pending": "あなたの判断を待っている提案",
  "home.sources": "データソース",
  "home.noPending": "判断を待っているものはありません。",
  "catalog.lead": "テーブルを選ぶと、行・列の意味が確認状況つきで出ます",
  "catalog.overview": "カタログの概要",
  "catalog.filter": "テーブル・列を絞り込む",
  "catalog.columns": "列",
  "catalog.column": "列",
  "catalog.item": "項目",
  "catalog.content": "内容",
  "catalog.state": "状態",
  "catalog.measures": "指標",
  "catalog.correspondences": "テーブルをまたぐ対応関係",
  "catalog.domainWide": "概念・用語・暦",
  "catalog.evidence": "根拠を見る",
  "catalog.noEvidence": "記録なし",
  "catalog.candidates": "件の候補",
  "state.human": "確定 · 人",
  "state.machine": "確定 · AI",
  "state.review": "判断待ち",
  "state.conflict": "競合",
  "state.missing": "不明",
  "review.lead": "AI が自分では確定しなかったもの。あなた自身の判断として記録されます",
  "review.presented":
    "エージェントが登録した提示 {n} への回答です。枠のついた項目が提示されたものです。",
  "review.withoutPresentation": "提示なしで回答する",
  "review.none": "判断を待っているものはありません。",
  "review.candidate": "候補",
  "review.whyNot": "AI が自分で確定しなかった理由",
  "review.for": "支持する根拠",
  "review.against": "反する根拠",
  "review.suggestion": "AI の見解",
  "review.consent": "同意する",
  "review.retire": "廃止に同意",
  "review.reject": "却下する",
  "review.correct": "訂正する",
  "review.unknown": "分からない",
  "review.choose": "これを選ぶ",
  "review.wording": "あなたの言葉で（訂正するときは必須）",
  "review.correctionNeedsWording": "訂正では、正しい内容を書いてください。",
  "review.recorded": "記録しました",
  "review.premises":
    "この項目は他の {n} 件を前提にしています。前提を却下すると、これも却下されます。",
  "review.domainWide": "ドメイン全体",
  "review.items": "件",
  "build.lead": "カタログを構築するために AI が実行する作業",
  "build.watch": "継続ビルド",
  "build.start": "継続ビルドを開始",
  "build.stop": "今のタスクの後で停止",
  "build.running": "実行中",
  "build.stopped": "停止中",
  "build.output": "最近の結果",
  "build.noOutput": "まだ出力はありません。",
  "build.tasks": "タスク",
  "build.resume": "再実行",
  "build.awaiting": "判断待ち",
  "query.lead": "登録したソースに SQL を実行します（読み取りのみ）",
  "query.run": "実行",
  "query.hint": "⌘↵ で実行",
  "query.truncated": "結果は途中で打ち切られました。",
  "chat.title": "エージェント",
  "chat.new": "新しい会話",
  "chat.placeholder": "カタログやデータについて質問する",
  "chat.send": "送信",
  "chat.stop": "止める",
  "chat.none": "エージェントは設定されていません。serve を --agent 付きで起動してください。",
  "chat.empty": "カタログの状況やデータについて聞いてみてください。",
  "chat.presented": "判断してほしい項目が提示されました（提示 {n}）。",
  "chat.answer": "AI の提案で判断する",
  "chat.cancelled": "止めました",
  "chat.failed": "失敗しました",
  "chat.running": "考えています…",
  "common.loading": "読み込み中…",
  "common.details": "詳細",
  "header.domain": "ドメイン",
  "header.succeeded": "成功",
  "header.failed": "失敗",
  "header.language": "表示言語",
  "nav.legend": "状態の表記",
  "home.confirmed": "確定した知識",
  "home.confirmedNote": "AI が確定 {machine}、人が確定 {human}",
  "home.awaitingNote": "提案を読んで判断する",
  "home.missingNote": "まだ誰も確定していない主要な項目",
  "home.buildRunning": "構築は実行中です。新しい提案が増えることがあります",
  "home.buildStopped": "構築は停止しています",
  "home.tables": "テーブル",
  "home.tablesAside": "確定 / 判断待ち / 不明",
  "home.user": "ユーザー {name}",
  "review.proposed": "AI が提案した値",
  "review.uncertain": "分からないこと",
  "review.suggestionNote": "参考意見です。判断はあなたが行います。",
  "review.decide": "あなたの判断",
  "review.record": "判断を記録する",
  "review.recordHint": "記録した判断は、あなた自身の判断としてカタログに残ります。",
  "review.wordingOptional": "判断の理由を書いてください（任意）",
  "review.wordingRequired": "正しい内容を書いてください（必須）",
  "review.waiting": "{n} 件が判断を待っています",
  "review.chooseLead": "採用する値を選んでください",
  "build.work": "作業",
  "build.state": "状態",
  "task.created": "待機中",
  "task.running": "実行中",
  "task.succeeded": "成功",
  "task.failed": "失敗",
  "catalog.table": "テーブル",
  "chat.operations": "CLI を {n} 回実行",
  "chat.hint": "⌘↵ で送信",
  "common.snapshot": "カタログの版",
} as const;

export type MessageKey = keyof typeof ja;

const en: Record<MessageKey, string> = {
  "nav.home": "Home",
  "nav.catalog": "Catalog",
  "nav.review": "AI proposals",
  "nav.build": "Build tasks",
  "nav.query": "Query",
  "home.lead": "What the catalog of the {domain} domain knows now",
  "home.overview": "Catalog overview",
  "home.byMachine": "Confirmed by AI",
  "home.byHuman": "Confirmed by people",
  "home.awaiting": "Awaiting your judgement",
  "home.missing": "Still unknown",
  "home.pending": "Proposals awaiting your judgement",
  "home.sources": "Data sources",
  "home.noPending": "Nothing awaits judgement.",
  "catalog.lead":
    "Pick a table to see the meaning of its rows and columns, with how each was confirmed",
  "catalog.overview": "Catalog overview",
  "catalog.filter": "Filter tables and columns",
  "catalog.columns": "Columns",
  "catalog.column": "Column",
  "catalog.item": "Item",
  "catalog.content": "Content",
  "catalog.state": "State",
  "catalog.measures": "Measures",
  "catalog.correspondences": "Correspondences across tables",
  "catalog.domainWide": "Concepts, terms, and calendars",
  "catalog.evidence": "Show evidence",
  "catalog.noEvidence": "None recorded",
  "catalog.candidates": "candidate(s)",
  "state.human": "Confirmed · person",
  "state.machine": "Confirmed · AI",
  "state.review": "Awaiting judgement",
  "state.conflict": "Conflict",
  "state.missing": "Unknown",
  "review.lead":
    "What the AI did not confirm by itself. Your answers are recorded as your own judgement",
  "review.presented":
    "Answering presentation {n}, which the agent registered. Outlined items are the ones it presented.",
  "review.withoutPresentation": "Answer without it",
  "review.none": "Nothing awaits judgement.",
  "review.candidate": "Candidate",
  "review.whyNot": "Why the AI did not confirm it",
  "review.for": "Evidence for",
  "review.against": "Evidence against",
  "review.suggestion": "The AI suggests",
  "review.consent": "Consent",
  "review.retire": "Consent to retire",
  "review.reject": "Reject",
  "review.correct": "Correct",
  "review.unknown": "Don't know",
  "review.choose": "Choose this",
  "review.wording": "In your words (required for a correction)",
  "review.correctionNeedsWording": "A correction states what is right.",
  "review.recorded": "Recorded",
  "review.premises": "This rests on {n} other item(s). Rejecting a premise rejects this too.",
  "review.domainWide": "Domain-wide",
  "review.items": "item(s)",
  "build.lead": "The work the AI runs to build the catalog",
  "build.watch": "Watching build",
  "build.start": "Start watching build",
  "build.stop": "Stop after the current task",
  "build.running": "Running",
  "build.stopped": "Stopped",
  "build.output": "Recent results",
  "build.noOutput": "No output yet.",
  "build.tasks": "Tasks",
  "build.resume": "Resume",
  "build.awaiting": "awaiting",
  "query.lead": "Run read-only SQL against the registered sources",
  "query.run": "Run",
  "query.hint": "⌘↵ to run",
  "query.truncated": "The result was truncated.",
  "chat.title": "Agent",
  "chat.new": "New conversation",
  "chat.placeholder": "Ask about the catalog or the data",
  "chat.send": "Send",
  "chat.stop": "Stop",
  "chat.none": "No agent is configured. Start serve with --agent.",
  "chat.empty": "Ask about the catalog or the data.",
  "chat.presented": "Items were presented for your judgement (presentation {n}).",
  "chat.answer": "Decide on AI proposals",
  "chat.cancelled": "Stopped",
  "chat.failed": "Failed",
  "chat.running": "Thinking…",
  "common.loading": "Loading…",
  "common.details": "Details",
  "header.domain": "Domain",
  "header.succeeded": "succeeded",
  "header.failed": "failed",
  "header.language": "Display language",
  "nav.legend": "State legend",
  "home.confirmed": "Confirmed knowledge",
  "home.confirmedNote": "{machine} by the AI, {human} by people",
  "home.awaitingNote": "Read the proposals and decide",
  "home.missingNote": "Core items no one has confirmed yet",
  "home.buildRunning": "The build is running. More proposals may arrive",
  "home.buildStopped": "The build is stopped",
  "home.tables": "Tables",
  "home.tablesAside": "Confirmed / awaiting / unknown",
  "home.user": "user {name}",
  "review.proposed": "Value the AI proposes",
  "review.uncertain": "What is uncertain",
  "review.suggestionNote": "A suggestion only. The judgement is yours.",
  "review.decide": "Your judgement",
  "review.record": "Record judgement",
  "review.recordHint": "What you record stays in the catalog as your own judgement.",
  "review.wordingOptional": "Why you decided so (optional)",
  "review.wordingRequired": "What is right (required)",
  "review.waiting": "{n} item(s) await judgement",
  "review.chooseLead": "Choose the value to adopt",
  "build.work": "Work",
  "build.state": "State",
  "task.created": "Created",
  "task.running": "Running",
  "task.succeeded": "Succeeded",
  "task.failed": "Failed",
  "catalog.table": "Table",
  "chat.operations": "Ran the CLI {n} time(s)",
  "chat.hint": "⌘↵ to send",
  "common.snapshot": "Catalog snapshot",
};

export type Language = "en" | "ja";

const LANGUAGE_KEY = "language";

/** The screen's language, as the person last chose it; English by default. */
export const language: Language = localStorage.getItem(LANGUAGE_KEY) === "ja" ? "ja" : "en";

/**
 * Switches the screen's language. The text is chosen when the page loads, so the page reloads; the
 * route and the agent session survive, as they live in the URL and session storage.
 */
export function setLanguage(next: Language): void {
  if (next === language) return;
  localStorage.setItem(LANGUAGE_KEY, next);
  location.reload();
}

export function t(key: MessageKey, values: Record<string, string | number> = {}): string {
  const text = (language === "ja" ? ja : en)[key];
  return text.replace(/\{(\w+)\}/g, (_, name: string) => String(values[name] ?? ""));
}

const PREDICATES_JA: Record<string, string> = {
  existence: "存在",
  "row-concept": "行が表すもの",
  "row-kind": "行の種類",
  "row-grain": "行の粒度",
  "row-inclusion": "含まれる行",
  key: "キー",
  meaning: "意味",
  "value-kind": "値の種類",
  unit: "単位",
  "null-meaning": "NULL の意味",
  "represented-concept": "指す対象",
  "time-meaning": "時刻の意味",
  "base-dataset": "基礎テーブル",
  "aggregation-rule": "集計ルール",
  filter: "絞り込み",
  "reference-time-field": "計上日",
  "default-time-granularity": "時間の粒度",
  "dimension-kind": "区分の種類",
  classification: "区分の式",
  hierarchy: "階層",
  "calendar-rule": "暦の規則",
  "written-form": "表記",
  "referenced-element": "指す要素",
  "set-relationship": "集合関係",
  "business-definition": "業務上の定義",
  multiplicity: "多重度",
  "physical-catalog-reference": "物理テーブル",
};

/** A predicate's name for the reader; the predicate itself in English. */
export function predicateName(predicate: string): string {
  if (predicate.startsWith("uniqueness:")) {
    const field = predicate.split(".").pop() ?? predicate;
    return language === "ja" ? `一意性（${field}）` : `uniqueness (${field})`;
  }
  return language === "ja" ? (PREDICATES_JA[predicate] ?? predicate) : predicate;
}

const CHECK_METHODS_JA: Record<string, string> = {
  DECLARED_ENFORCED: "制約（強制あり）",
  DECLARED_UNENFORCED: "宣言（強制なし）",
  DATA_CHECK: "データ検査",
  DOCUMENT: "文書",
  INFERENCE: "推論",
};

const CHECK_RESULTS_JA: Record<string, string> = {
  SUPPORTED: "✓ 支持",
  REFUTED: "✗ 反証",
  UNDECIDABLE: "? 判定不能",
};

export function checkMethodName(method: string): string {
  return language === "ja" ? (CHECK_METHODS_JA[method] ?? method) : method.toLowerCase();
}

export function checkResultName(result: string): string {
  return language === "ja" ? (CHECK_RESULTS_JA[result] ?? result) : result.toLowerCase();
}

export function suggestionName(suggestion: string | undefined): string {
  if (!suggestion) return "-";
  if (language !== "ja") return suggestion;
  return ({ consent: "同意", reject: "却下" } as Record<string, string>)[suggestion] ?? suggestion;
}
