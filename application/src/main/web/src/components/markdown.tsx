import type { ReactNode } from "react";

// Renders the Markdown subset agents write as React elements, never as HTML, so nothing the agent
// writes can inject markup.

function inline(text: string): ReactNode[] {
  const nodes: ReactNode[] = [];
  let last = 0;
  for (const match of text.matchAll(/(`[^`]+`|\*\*[^*]+\*\*)/g)) {
    const index = match.index ?? 0;
    if (index > last) nodes.push(text.slice(last, index));
    const token = match[0];
    nodes.push(
      token.startsWith("`") ? (
        <code key={index} className="rounded bg-side px-1 font-mono text-[12px] break-all">
          {token.slice(1, -1)}
        </code>
      ) : (
        <strong key={index}>{token.slice(2, -2)}</strong>
      ),
    );
    last = index + token.length;
  }
  if (last < text.length) nodes.push(text.slice(last));
  return nodes;
}

function cells(line: string): string[] {
  return line
    .trim()
    .replace(/^\|/, "")
    .replace(/\|$/, "")
    .split("|")
    .map((cell) => cell.trim());
}

const LIST = /^\s*([-*]|\d+\.)\s/;
const TABLE = /^\s*\|/;
const FENCE = /^\s*```/;

export function Markdown({ text }: { text: string }) {
  const lines = text.split("\n");
  const blocks: ReactNode[] = [];
  let index = 0;
  while (index < lines.length) {
    const line = lines[index] ?? "";
    const key = blocks.length;
    if (FENCE.test(line)) {
      const code: string[] = [];
      index++;
      while (index < lines.length && !FENCE.test(lines[index] ?? ""))
        code.push(lines[index++] ?? "");
      index++;
      blocks.push(
        <pre key={key} className="mb-2 overflow-auto rounded-md bg-side p-2 font-mono text-[12px]">
          {code.join("\n")}
        </pre>,
      );
    } else if (/^#{1,6}\s/.test(line)) {
      blocks.push(
        <div key={key} className="mt-3 mb-1.5 font-semibold">
          {inline(line.replace(/^#+\s*/, ""))}
        </div>,
      );
      index++;
    } else if (TABLE.test(line)) {
      const rows: string[] = [];
      while (index < lines.length && TABLE.test(lines[index] ?? ""))
        rows.push(lines[index++] ?? "");
      const body = rows.filter((row) => !/^\s*\|[\s:|-]+\|\s*$/.test(row));
      blocks.push(
        <div key={key} className="mb-2 overflow-auto">
          <table className="text-[12px]">
            <tbody>
              {body.map((row, rowIndex) => (
                // biome-ignore lint/suspicious/noArrayIndexKey: rows of a rendered text
                <tr key={rowIndex}>
                  {cells(row).map((cell, cellIndex) =>
                    rowIndex === 0 ? (
                      // biome-ignore lint/suspicious/noArrayIndexKey: cells of a rendered text
                      <th key={cellIndex} className="border-b border-line px-1.5 py-0.5 text-left">
                        {inline(cell)}
                      </th>
                    ) : (
                      // biome-ignore lint/suspicious/noArrayIndexKey: cells of a rendered text
                      <td key={cellIndex} className="border-b border-line px-1.5 py-0.5">
                        {inline(cell)}
                      </td>
                    ),
                  )}
                </tr>
              ))}
            </tbody>
          </table>
        </div>,
      );
    } else if (LIST.test(line)) {
      const items: ReactNode[] = [];
      while (index < lines.length && LIST.test(lines[index] ?? "")) {
        const item = lines[index++] ?? "";
        const depth = Math.floor((item.match(/^\s*/)?.[0].length ?? 0) / 2);
        items.push(
          <li key={items.length} style={{ marginLeft: depth * 16 }}>
            {inline(item.replace(LIST, ""))}
          </li>,
        );
      }
      blocks.push(
        <ul key={key} className="mb-2 list-disc pl-5">
          {items}
        </ul>,
      );
    } else if (!line.trim()) {
      index++;
    } else {
      const paragraph: string[] = [];
      while (
        index < lines.length &&
        (lines[index] ?? "").trim() &&
        !/^(#|\s*\||\s*([-*]|\d+\.)\s|\s*```)/.test(lines[index] ?? "")
      ) {
        paragraph.push(lines[index++] ?? "");
      }
      blocks.push(
        <p key={key} className="mb-2 whitespace-pre-wrap">
          {inline(paragraph.join("\n"))}
        </p>,
      );
    }
  }
  return <>{blocks}</>;
}
