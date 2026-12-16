import type { ReactNode } from "react";

// Renders one line of agent-written text with its inline Markdown as React elements, never as HTML,
// so nothing the agent writes can inject markup. Whole agent responses render through Streamdown
// (components/ai-elements/message.tsx).

function inline(text: string): ReactNode[] {
  const nodes: ReactNode[] = [];
  let last = 0;
  for (const match of text.matchAll(/(`[^`]+`|\*\*[^*]+\*\*)/g)) {
    const index = match.index ?? 0;
    if (index > last) nodes.push(text.slice(last, index));
    const token = match[0];
    nodes.push(
      token.startsWith("`") ? (
        <code
          key={index}
          className="rounded border border-line-soft bg-background px-1 font-mono text-[12px] break-all text-ink-2"
        >
          {token.slice(1, -1)}
        </code>
      ) : (
        <strong key={index} className="font-semibold text-foreground">
          {token.slice(2, -2)}
        </strong>
      ),
    );
    last = index + token.length;
  }
  if (last < text.length) nodes.push(text.slice(last));
  return nodes;
}

/** One line of agent-written text with its inline Markdown: code spans and bold. */
export function Inline({ text }: { text: string }) {
  return <>{inline(text)}</>;
}
