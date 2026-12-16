import { useQueryClient } from "@tanstack/react-query";
import { Loader2, MessageSquarePlus, Square } from "lucide-react";
import { type FormEvent, useCallback, useEffect, useRef, useState } from "react";
import { Markdown } from "@/components/markdown";
import { Failure } from "@/components/page";
import { Button } from "@/components/ui/button";
import { Glyph } from "@/components/ui/glyph";
import { type AgentEvent, type AgentEvents, api, query } from "@/lib/api";
import { t } from "@/lib/i18n";
import { href } from "@/lib/route";
import { cn } from "@/lib/utils";

const SESSION_KEY = "agent-session";

type Operation = { id: string; command: string; output?: string; failed?: boolean };

type Entry =
  | { kind: "user"; key: number; text: string }
  | { kind: "agent"; key: number; text: string }
  | { kind: "operation"; key: number; operation: Operation }
  | { kind: "presentation"; key: number; presentation: number; facts: string[] }
  | { kind: "end"; key: number; outcome: "failed" | "cancelled"; message: string | null };

/** Folds the session's events into what the conversation shows. */
function fold(events: AgentEvent[]): Entry[] {
  const entries: Entry[] = [];
  const operations = new Map<string, Operation>();
  let lastPresent = "";
  for (const event of events) {
    switch (event.type) {
      case "user-message":
        entries.push({ kind: "user", key: event.sequence, text: event.text });
        break;
      case "text":
        entries.push({ kind: "agent", key: event.sequence, text: event.text });
        break;
      case "operation": {
        const operation: Operation = { id: event.id, command: event.command };
        operations.set(event.id, operation);
        if (/semantic\s+present/.test(event.command)) lastPresent = event.command;
        entries.push({ kind: "operation", key: event.sequence, operation });
        break;
      }
      case "operation-result": {
        const operation = operations.get(event.id);
        if (operation) {
          operation.output = event.output;
          operation.failed = event.failed;
        }
        break;
      }
      case "presentation": {
        const facts = [...lastPresent.matchAll(/--fact[ =](\S+)/g)].map((match) =>
          (match[1] ?? "").replace(/^['"]|['"]$/g, ""),
        );
        entries.push({
          kind: "presentation",
          key: event.sequence,
          presentation: event.presentation,
          facts,
        });
        break;
      }
      case "turn-end":
        if (event.outcome !== "completed") {
          entries.push({
            kind: "end",
            key: event.sequence,
            outcome: event.outcome,
            message: event.message,
          });
        }
        break;
      default: {
        const unreachable: never = event;
        return unreachable;
      }
    }
  }
  return entries;
}

function OperationView({ operation }: { operation: Operation }) {
  return (
    <details
      className={cn(
        "group rounded-md border border-border bg-background",
        operation.failed && "border-destructive/40",
      )}
    >
      <summary className="flex cursor-pointer list-none items-center gap-2 px-2.5 py-[7px] text-xs text-muted-foreground [&::-webkit-details-marker]:hidden">
        <svg
          width="10"
          height="10"
          viewBox="0 0 10 10"
          aria-hidden="true"
          className="shrink-0 transition-transform group-open:rotate-90"
        >
          <path d="m3.5 2 3 3-3 3" fill="none" stroke="currentColor" strokeWidth="1.3" />
        </svg>
        <code
          className={cn(
            "min-w-0 truncate font-mono text-xs text-[#b8bfc8]",
            operation.failed && "text-destructive",
          )}
        >
          {operation.command}
        </code>
        {operation.output === undefined && (
          <Loader2 className="ml-auto size-3 shrink-0 animate-spin" />
        )}
      </summary>
      <pre className="m-0 max-h-60 overflow-auto border-t border-line-soft py-2 pr-2.5 pl-[30px] font-mono text-xs break-all whitespace-pre-wrap text-muted-foreground">
        {operation.output ?? "…"}
      </pre>
    </details>
  );
}

type Block =
  | Exclude<Entry, { kind: "operation" }>
  | { kind: "operations"; key: number; operations: Operation[] };

/** Runs of operations as one block, so a turn's CLI calls read as one step. */
function blocks(entries: Entry[]): Block[] {
  const result: Block[] = [];
  for (const entry of entries) {
    const last = result.at(-1);
    if (entry.kind !== "operation") result.push(entry);
    else if (last?.kind === "operations") last.operations.push(entry.operation);
    else result.push({ kind: "operations", key: entry.key, operations: [entry.operation] });
  }
  return result;
}

function useSession() {
  const [session, setSession] = useState<string | null>(() => sessionStorage.getItem(SESSION_KEY));
  const [events, setEvents] = useState<AgentEvent[]>([]);
  const [running, setRunning] = useState(false);
  const client = useQueryClient();

  useEffect(() => {
    if (!session) return;
    let active = true;
    let after = 0;
    setEvents([]);
    (async () => {
      while (active) {
        try {
          const page = await api<AgentEvents>(
            "agent-events",
            "GET",
            `/api/agent/sessions/${session}/events${query({ after: String(after), wait: "25000" })}`,
          );
          if (!active) return;
          if (page.events.length > 0) {
            after = page.events.at(-1)?.sequence ?? after;
            setEvents((previous) => [...previous, ...page.events]);
            if (
              page.events.some(
                (event) => event.type === "turn-end" || event.type === "presentation",
              )
            ) {
              client.invalidateQueries();
            }
          }
          setRunning(page.running);
        } catch (error) {
          if (error instanceof Error && "code" in error && error.code === "NOT_FOUND") {
            sessionStorage.removeItem(SESSION_KEY);
            setSession(null);
            return;
          }
          await new Promise((resolve) => setTimeout(resolve, 2000));
        }
      }
    })();
    return () => {
      active = false;
    };
  }, [session, client]);

  const send = useCallback(
    async (text: string) => {
      let id = session;
      if (!id) {
        const created = await api<{ session: string }>(
          "agent-session",
          "POST",
          "/api/agent/sessions",
          {},
        );
        id = created.session;
        sessionStorage.setItem(SESSION_KEY, id);
        setSession(id);
      }
      await api("agent-message", "POST", `/api/agent/sessions/${id}/messages`, { text });
      setRunning(true);
    },
    [session],
  );

  const cancel = useCallback(() => {
    if (session) void api("agent-cancel", "POST", `/api/agent/sessions/${session}/cancel`, {});
  }, [session]);

  const reset = useCallback(() => {
    sessionStorage.removeItem(SESSION_KEY);
    setSession(null);
    setEvents([]);
    setRunning(false);
  }, []);

  return { events, running, send, cancel, reset };
}

export function Chat({ agent }: { agent: Record<string, string> | null }) {
  const { events, running, send, cancel, reset } = useSession();
  const [text, setText] = useState("");
  const [error, setError] = useState<unknown>(null);
  const log = useRef<HTMLDivElement>(null);
  const entries = fold(events);

  // biome-ignore lint/correctness/useExhaustiveDependencies: scroll when entries arrive
  useEffect(() => {
    const element = log.current;
    if (element) element.scrollTop = element.scrollHeight;
  }, [entries.length]);

  const submit = async (event?: FormEvent) => {
    event?.preventDefault();
    const message = text.trim();
    if (!message || running) return;
    setError(null);
    try {
      await send(message);
      setText("");
    } catch (failure) {
      setError(failure);
    }
  };

  return (
    <aside
      aria-label={t("chat.title")}
      className="flex min-h-0 flex-col border-l border-border bg-card"
    >
      <div className="flex items-center gap-2.5 border-b border-border py-2.5 pr-2.5 pl-[18px]">
        <h2 className="m-0 text-[15px] font-semibold">{t("chat.title")}</h2>
        {agent && (
          <span className="ml-auto flex items-center gap-1.5 truncate text-xs text-muted-foreground">
            <i className="inline-block size-1.5 rounded-full bg-person" />
            {Object.values(agent).join(" ")}
          </span>
        )}
        <Button
          variant="ghost"
          size="icon"
          className={cn(!agent && "ml-auto")}
          onClick={reset}
          title={t("chat.new")}
          aria-label={t("chat.new")}
        >
          <MessageSquarePlus />
        </Button>
      </div>
      <div
        ref={log}
        className="flex flex-1 flex-col gap-3.5 overflow-auto px-[18px] pt-[18px] pb-2 text-sm leading-[1.85]"
      >
        {!agent ? (
          <p className="m-0 text-muted-foreground">{t("chat.none")}</p>
        ) : entries.length === 0 ? (
          <p className="m-0 mt-8 text-center text-balance text-muted-foreground">
            {t("chat.empty")}
          </p>
        ) : (
          blocks(entries).map((block) => {
            switch (block.kind) {
              case "user":
                return (
                  <div
                    key={block.key}
                    className="max-w-[88%] self-end rounded-[8px_8px_2px_8px] border border-[#323d4a] bg-[#27303b] px-3.5 py-2.5 leading-[1.8] whitespace-pre-wrap"
                  >
                    {block.text}
                  </div>
                );
              case "agent":
                return (
                  <div key={block.key} className="text-prose">
                    <Markdown text={block.text} />
                  </div>
                );
              case "operations":
                return (
                  <div key={block.key} className="flex flex-col gap-1.5">
                    <span className="text-xs text-muted-foreground">
                      {t("chat.operations", { n: block.operations.length })}
                    </span>
                    {block.operations.map((operation) => (
                      <OperationView key={operation.id} operation={operation} />
                    ))}
                  </div>
                );
              case "presentation":
                return (
                  <a
                    key={block.key}
                    href={href("review", {
                      presentation: String(block.presentation),
                      facts: block.facts.join(" "),
                    })}
                    className="flex items-start gap-3 rounded-md border border-awaiting/40 bg-awaiting/[0.05] px-3.5 py-3 no-underline hover:bg-awaiting/[0.09]"
                  >
                    <Glyph state="review" className="mt-[7px]" />
                    <span>
                      <span className="block leading-[1.7] text-foreground">
                        {t("chat.presented", { n: block.presentation })}
                      </span>
                      <span className="mt-1 block text-[13px] text-awaiting">
                        {t("chat.answer")}
                      </span>
                    </span>
                  </a>
                );
              case "end":
                return (
                  <div
                    key={block.key}
                    className={cn(
                      "text-xs",
                      block.outcome === "failed" ? "text-destructive" : "text-muted-foreground",
                    )}
                  >
                    {block.outcome === "failed" ? t("chat.failed") : t("chat.cancelled")}
                    {block.message ? `: ${block.message}` : ""}
                  </div>
                );
              default: {
                const unreachable: never = block;
                return unreachable;
              }
            }
          })
        )}
        {running && (
          <div className="flex items-center gap-2 text-xs text-muted-foreground">
            <Loader2 className="size-3 animate-spin" />
            {t("chat.running")}
          </div>
        )}
      </div>
      {agent && (
        <form onSubmit={submit} className="border-t border-border px-3.5 pt-3 pb-3.5">
          {error !== null && <Failure error={error} />}
          <div className="rounded-md border border-border bg-background px-3 py-2.5 focus-within:border-[#3d4f66] focus-within:shadow-[0_0_0_2px_rgb(91_155_224/0.25)]">
            <textarea
              rows={2}
              value={text}
              onChange={(event) => setText(event.target.value)}
              onKeyDown={(event) => {
                if (event.key === "Enter" && (event.metaKey || event.ctrlKey)) void submit();
              }}
              aria-label={t("chat.placeholder")}
              placeholder={t("chat.placeholder")}
              className="w-full resize-none border-0 bg-transparent text-sm leading-[1.7] text-foreground outline-none placeholder:text-faint focus-visible:outline-none"
            />
            <div className="mt-1 flex items-center gap-2 text-xs text-muted-foreground">
              <span>{t("chat.hint")}</span>
              {running && (
                <Button
                  type="button"
                  variant="outline"
                  size="sm"
                  className="ml-auto h-7"
                  onClick={cancel}
                >
                  <Square />
                  {t("chat.stop")}
                </Button>
              )}
              <Button
                type="submit"
                variant="outline"
                size="sm"
                className={cn("h-7", !running && "ml-auto")}
                disabled={running || !text.trim()}
              >
                {t("chat.send")}
              </Button>
            </div>
          </div>
        </form>
      )}
    </aside>
  );
}
