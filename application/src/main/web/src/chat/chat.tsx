import { useQueryClient } from "@tanstack/react-query";
import { Bot, Loader2, MessageSquarePlus, Send, Square, Terminal } from "lucide-react";
import { type FormEvent, useCallback, useEffect, useRef, useState } from "react";
import { Markdown } from "@/components/markdown";
import { Failure } from "@/components/page";
import { Button } from "@/components/ui/button";
import { Textarea } from "@/components/ui/textarea";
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
        "group mb-2 rounded-md border border-line text-xs",
        operation.failed && "border-bad/40",
      )}
    >
      <summary className="flex cursor-pointer items-center gap-1.5 overflow-hidden px-2 py-1 font-mono text-ink-2">
        <Terminal className="size-3 shrink-0" />
        <span className={cn("truncate", operation.failed && "text-bad")}>{operation.command}</span>
        {operation.output === undefined && (
          <Loader2 className="ml-auto size-3 shrink-0 animate-spin" />
        )}
      </summary>
      <pre className="max-h-60 overflow-auto border-t border-line bg-side px-2 py-1.5 font-mono whitespace-pre-wrap">
        {operation.output ?? "…"}
      </pre>
    </details>
  );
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
    <aside className="flex min-h-0 flex-col border-l border-line bg-white">
      <div className="flex h-12 items-center gap-2 border-b border-line px-4">
        <Bot className="size-4 text-brand" />
        <span className="font-semibold">{t("chat.title")}</span>
        <span className="truncate text-xs text-muted">
          {agent ? Object.values(agent).join(" · ") : ""}
        </span>
        <Button variant="ghost" size="sm" className="ml-auto" onClick={reset} title={t("chat.new")}>
          <MessageSquarePlus />
          {t("chat.new")}
        </Button>
      </div>
      <div ref={log} className="flex-1 overflow-auto px-4 py-3 text-[13.5px] leading-relaxed">
        {!agent ? (
          <p className="text-muted">{t("chat.none")}</p>
        ) : entries.length === 0 ? (
          <p className="mt-8 text-center text-muted">{t("chat.empty")}</p>
        ) : (
          entries.map((entry) => {
            switch (entry.kind) {
              case "user":
                return (
                  <div
                    key={entry.key}
                    className="mb-3 ml-8 rounded-lg bg-brand-soft px-3 py-2 whitespace-pre-wrap"
                  >
                    {entry.text}
                  </div>
                );
              case "agent":
                return (
                  <div key={entry.key} className="mb-2">
                    <Markdown text={entry.text} />
                  </div>
                );
              case "operation":
                return <OperationView key={entry.key} operation={entry.operation} />;
              case "presentation":
                return (
                  <div
                    key={entry.key}
                    className="mb-3 rounded-lg border border-warn/30 bg-warn-soft px-3 py-2 text-warn"
                  >
                    {t("chat.presented", { n: entry.presentation })}{" "}
                    <a
                      className="font-semibold underline"
                      href={href("review", {
                        presentation: String(entry.presentation),
                        facts: entry.facts.join(" "),
                      })}
                    >
                      {t("chat.answer")}
                    </a>
                  </div>
                );
              case "end":
                return (
                  <div
                    key={entry.key}
                    className={cn(
                      "mb-3 text-xs",
                      entry.outcome === "failed" ? "text-bad" : "text-muted",
                    )}
                  >
                    {entry.outcome === "failed" ? t("chat.failed") : t("chat.cancelled")}
                    {entry.message ? `: ${entry.message}` : ""}
                  </div>
                );
              default: {
                const unreachable: never = entry;
                return unreachable;
              }
            }
          })
        )}
        {running && (
          <div className="flex items-center gap-2 text-xs text-muted">
            <Loader2 className="size-3 animate-spin" />
            {t("chat.running")}
          </div>
        )}
      </div>
      {agent && (
        <form onSubmit={submit} className="border-t border-line p-3">
          {error !== null && <Failure error={error} />}
          <Textarea
            rows={3}
            value={text}
            onChange={(event) => setText(event.target.value)}
            onKeyDown={(event) => {
              if (event.key === "Enter" && (event.metaKey || event.ctrlKey)) void submit();
            }}
            placeholder={t("chat.placeholder")}
          />
          <div className="mt-2 flex justify-end gap-2">
            {running && (
              <Button type="button" variant="outline" size="sm" onClick={cancel}>
                <Square />
                {t("chat.stop")}
              </Button>
            )}
            <Button type="submit" size="sm" disabled={running || !text.trim()}>
              <Send />
              {t("chat.send")}
            </Button>
          </div>
        </form>
      )}
    </aside>
  );
}
