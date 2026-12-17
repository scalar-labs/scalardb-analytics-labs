import { useQueryClient } from "@tanstack/react-query";
import { Loader2, MessageSquarePlus, PanelRightClose, PanelRightOpen } from "lucide-react";
import { useCallback, useEffect, useRef, useState } from "react";
import type { ControlsConfig, LinkSafetyConfig, StreamdownTranslations } from "streamdown/core";
import {
  Conversation,
  ConversationContent,
  ConversationEmptyState,
  ConversationScrollButton,
} from "@/components/ai-elements/conversation";
import { Message, MessageContent, MessageResponse } from "@/components/ai-elements/message";
import {
  PromptInput,
  PromptInputBody,
  PromptInputFooter,
  PromptInputProvider,
  PromptInputSubmit,
  PromptInputTextarea,
  usePromptInputController,
} from "@/components/ai-elements/prompt-input";
import {
  Tool,
  ToolContent,
  ToolHeader,
  ToolOutput,
  type ToolState,
} from "@/components/ai-elements/tool";
import { Failure } from "@/components/page";
import { Button } from "@/components/ui/button";
import { Glyph } from "@/components/ui/glyph";
import { type AgentEvent, type AgentEvents, api, query } from "@/lib/api";
import { t } from "@/lib/i18n";
import { href } from "@/lib/route";
import { cn } from "@/lib/utils";

const SESSION_KEY = "agent-session";
const PINNED_KEY = "agent-pane-pinned";

/** A CLI command the agent ran: running until its result arrives, or unfinished if the turn ends first. */
type Operation = {
  id: string;
  command: string;
  result:
    | { state: "running" }
    | { state: "succeeded" | "failed"; output: string }
    | { state: "unfinished" };
};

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
        const operation: Operation = {
          id: event.id,
          command: event.command,
          result: { state: "running" },
        };
        operations.set(event.id, operation);
        if (/semantic\s+present/.test(event.command)) lastPresent = event.command;
        entries.push({ kind: "operation", key: event.sequence, operation });
        break;
      }
      case "operation-result": {
        const operation = operations.get(event.id);
        if (operation) {
          operation.result = {
            state: event.failed ? "failed" : "succeeded",
            output: event.output,
          };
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
        for (const operation of operations.values()) {
          if (operation.result.state === "running") operation.result = { state: "unfinished" };
        }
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
  // A message on its way, and whether the session's state has been read since it was restored:
  // until both settle, a turn may be running that `running` does not show yet.
  const [sending, setSending] = useState(false);
  const [known, setKnown] = useState(session === null);
  const client = useQueryClient();

  useEffect(() => {
    if (!session) {
      setKnown(true);
      return;
    }
    setKnown(false);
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
          setKnown(true);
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
      setSending(true);
      try {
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
      } finally {
        setSending(false);
      }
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

  return { events, running, busy: running || sending || !known, send, cancel, reset };
}

// Streamdown's own controls, limited to copying, with their words in the screen's language.
const RESPONSE_CONTROLS: ControlsConfig = {
  table: { copy: true, download: false, fullscreen: false },
  code: { copy: true, download: false },
  image: false,
  mermaid: false,
};

const RESPONSE_TRANSLATIONS: Partial<StreamdownTranslations> = {
  copyCode: t("chat.md.copyCode"),
  copied: t("chat.md.copied"),
  copyTable: t("chat.md.copyTable"),
  copyTableAsMarkdown: t("chat.md.copyTableAsMarkdown"),
  copyTableAsCsv: t("chat.md.copyTableAsCsv"),
  copyTableAsTsv: t("chat.md.copyTableAsTsv"),
  copyLink: t("chat.md.copyLink"),
  openLink: t("chat.md.openLink"),
  openExternalLink: t("chat.md.openExternalLink"),
  externalLinkWarning: t("chat.md.externalLinkWarning"),
  close: t("chat.md.close"),
  imageNotAvailable: t("chat.md.imageNotAvailable"),
};

// Links into this UI open directly; links elsewhere ask first.
const LINK_SAFETY: LinkSafetyConfig = {
  enabled: true,
  onLinkCheck: (url) => url.startsWith("#"),
};

const TOOL_STATE_LABELS: Record<ToolState, string> = {
  running: t("task.running"),
  succeeded: t("task.succeeded"),
  failed: t("task.failed"),
  unfinished: t("chat.tool.unfinishedState"),
};

function operationOutput(operation: Operation): string {
  const { result } = operation;
  switch (result.state) {
    case "running":
      return t("chat.tool.pending");
    case "unfinished":
      return t("chat.tool.unfinished");
    case "succeeded":
    case "failed":
      return result.output || t("chat.tool.empty");
    default: {
      const unreachable: never = result;
      return unreachable;
    }
  }
}

function ConversationBlock({ block }: { block: Block }) {
  switch (block.kind) {
    case "user":
      return (
        <Message from="user" className="max-w-[88%]">
          <MessageContent className="rounded-[8px_8px_2px_8px] border border-[#323d4a] bg-[#27303b] px-3.5 py-2.5 leading-[1.8] whitespace-pre-wrap group-[.is-user]:rounded-[8px_8px_2px_8px] group-[.is-user]:bg-[#27303b] group-[.is-user]:px-3.5 group-[.is-user]:py-2.5">
            {block.text}
          </MessageContent>
        </Message>
      );
    case "agent":
      return (
        <Message from="assistant" className="max-w-full">
          <MessageContent className="agent-response w-full text-sm leading-[1.85] text-prose group-[.is-assistant]:text-prose">
            <MessageResponse
              mode="static"
              parseIncompleteMarkdown={false}
              controls={RESPONSE_CONTROLS}
              translations={RESPONSE_TRANSLATIONS}
              linkSafety={LINK_SAFETY}
              shikiTheme={["github-dark-default", "github-dark-default"]}
            >
              {block.text}
            </MessageResponse>
          </MessageContent>
        </Message>
      );
    case "operations":
      return (
        <div className="flex flex-col gap-1.5">
          <span className="text-xs text-muted-foreground">
            {t("chat.operations", { n: block.operations.length })}
          </span>
          {block.operations.map((operation) => {
            const { state } = operation.result;
            return (
              <Tool key={operation.id} data-failed={state === "failed"}>
                <ToolHeader
                  title={operation.command}
                  state={state}
                  stateLabel={TOOL_STATE_LABELS[state]}
                />
                <ToolContent>
                  <ToolOutput>{operationOutput(operation)}</ToolOutput>
                </ToolContent>
              </Tool>
            );
          })}
        </div>
      );
    case "presentation":
      return (
        <a
          href={href("review", {
            presentation: String(block.presentation),
            facts: block.facts.join(" "),
          })}
          className="flex items-start gap-3 rounded-md border border-awaiting/40 bg-awaiting/[0.05] px-3.5 py-3 text-sm no-underline hover:bg-awaiting/[0.09]"
        >
          <Glyph state="review" className="mt-[7px]" />
          <span>
            <span className="block leading-[1.7] text-foreground">
              {t("chat.presented", { n: block.presentation })}
            </span>
            <span className="mt-1 block text-[13px] text-awaiting">{t("chat.answer")}</span>
          </span>
        </a>
      );
    case "end":
      return (
        <div
          role={block.outcome === "failed" ? "alert" : undefined}
          className={cn(
            "rounded-md border px-3 py-2 text-xs leading-[1.7]",
            block.outcome === "failed"
              ? "border-destructive/40 bg-destructive/[0.06] text-destructive"
              : "border-line-soft text-muted-foreground",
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
}

/** The message box: Enter sends, Shift+Enter starts a new line, and the button stops a turn. */
function Composer({
  running,
  send,
  cancel,
}: {
  running: boolean;
  send: (text: string) => Promise<void>;
  cancel: () => void;
}) {
  const controller = usePromptInputController();
  const [sending, setSending] = useState(false);
  const [error, setError] = useState<unknown>(null);
  const empty = !controller.textInput.value.trim();

  const submit = async ({ text }: { text: string }) => {
    const message = text.trim();
    // A rejection keeps the text in the box, so nothing typed is lost.
    if (!message || running) throw new Error("not sent");
    setError(null);
    setSending(true);
    try {
      await send(message);
    } catch (failure) {
      setError(failure);
      throw failure;
    } finally {
      setSending(false);
    }
  };

  const status = sending ? "submitted" : running ? "streaming" : error !== null ? "error" : "ready";

  return (
    <div className="border-t border-border px-3.5 pt-3 pb-3.5">
      {error !== null && (
        <div className="mb-2">
          <Failure error={error} />
        </div>
      )}
      <PromptInput onSubmit={submit} maxFiles={0}>
        <PromptInputBody>
          <PromptInputTextarea
            aria-label={t("chat.placeholder")}
            placeholder={t("chat.placeholder")}
            onPaste={() => {}}
            onKeyDown={(event) => {
              // While the agent works, Enter does not send; the text stays for the next turn.
              if (event.key === "Enter" && !event.shiftKey && running) event.preventDefault();
            }}
            className="min-h-[3.4rem] px-3 pt-2.5 text-sm leading-[1.7] text-foreground placeholder:text-faint"
          />
        </PromptInputBody>
        <PromptInputFooter className="px-3 pb-2">
          <span className="text-xs font-normal text-muted-foreground">{t("chat.hint")}</span>
          <PromptInputSubmit
            status={status}
            onStop={cancel}
            disabled={!running && (sending || empty)}
            aria-label={running ? t("chat.stop") : t("chat.send")}
            title={running ? t("chat.stop") : t("chat.send")}
            variant={running ? "outline" : "default"}
            size="icon-sm"
            className="ml-auto size-7 rounded-md"
          />
        </PromptInputFooter>
      </PromptInput>
    </div>
  );
}

/**
 * The agent pane. It widens while the person works in it, so a conversation has room beside the
 * page, and returns to its normal width when they click or move focus anywhere else, unless they
 * pinned it wide. The layout in app.tsx reads `data-expanded` to size its column.
 *
 * Where the person works is read from every pointer press and focus change in the document, not from
 * the pane's own blur: a focused control that is replaced, such as Send turning into Stop, loses
 * focus without a blur, which would leave the pane wide for good.
 */
export function Chat({ agent }: { agent: Record<string, string> | null }) {
  const { events, running, busy, send, cancel, reset } = useSession();
  const [focused, setFocused] = useState(false);
  const [pinned, setPinned] = useState(() => localStorage.getItem(PINNED_KEY) === "true");
  const entries = fold(events);
  const expanded = pinned || focused;

  // The width button widens a narrow pane and keeps it wide, and returns a wide one to its normal
  // width, whether focus or the pin widened it.
  const toggleWidth = () => {
    const next = !expanded;
    localStorage.setItem(PINNED_KEY, String(next));
    setPinned(next);
    if (!next) {
      setFocused(false);
      if (document.activeElement instanceof HTMLElement) document.activeElement.blur();
    }
  };

  const pane = useRef<HTMLElement>(null);
  useEffect(() => {
    const track = (event: Event) => {
      const target = event.target;
      // The width button decides the width itself, from the width before it was pressed.
      if (target instanceof Element && target.closest("[data-pane-width]")) return;
      setFocused(target instanceof Node && (pane.current?.contains(target) ?? false));
    };
    document.addEventListener("pointerdown", track, true);
    document.addEventListener("focusin", track, true);
    return () => {
      document.removeEventListener("pointerdown", track, true);
      document.removeEventListener("focusin", track, true);
    };
  }, []);

  return (
    <aside
      ref={pane}
      aria-label={t("chat.title")}
      data-expanded={expanded}
      tabIndex={-1}
      className="flex min-h-0 min-w-0 flex-col border-l border-border bg-card outline-none data-[expanded=true]:shadow-[-12px_0_24px_-16px_rgb(0_0_0/0.6)]"
    >
      <div className="flex items-center gap-1 border-b border-border py-2.5 pr-2.5 pl-[18px]">
        <h2 className="m-0 mr-1.5 text-[15px] font-semibold">{t("chat.title")}</h2>
        {agent && (
          <span className="ml-auto flex min-w-0 items-center gap-1.5 truncate pr-1 text-xs text-muted-foreground">
            <i className="inline-block size-1.5 shrink-0 rounded-full bg-person" />
            <span className="truncate">{Object.values(agent).join(" ")}</span>
          </span>
        )}
        <Button
          variant="ghost"
          size="icon"
          className={cn(!agent && "ml-auto", expanded && "text-foreground")}
          data-pane-width
          onClick={toggleWidth}
          aria-pressed={expanded}
          title={expanded ? t("chat.unpin") : t("chat.pin")}
          aria-label={expanded ? t("chat.unpin") : t("chat.pin")}
        >
          {expanded ? <PanelRightClose /> : <PanelRightOpen />}
        </Button>
        <Button
          variant="ghost"
          size="icon"
          onClick={reset}
          // A running turn can still change the catalog; it is stopped and ended before it is left.
          disabled={busy}
          title={t("chat.new")}
          aria-label={t("chat.new")}
        >
          <MessageSquarePlus />
        </Button>
      </div>
      {!agent ? (
        <p className="m-0 px-[18px] pt-[18px] text-sm text-muted-foreground">{t("chat.none")}</p>
      ) : (
        <>
          <Conversation className="min-h-0" initial="instant">
            <ConversationContent className="gap-3.5 px-[18px] pt-[18px] pb-3 text-sm leading-[1.85]">
              {entries.length === 0 ? (
                <ConversationEmptyState className="mt-8 h-auto p-0 text-balance text-muted-foreground">
                  <p className="m-0 text-sm">{t("chat.empty")}</p>
                </ConversationEmptyState>
              ) : (
                blocks(entries).map((block) => <ConversationBlock key={block.key} block={block} />)
              )}
              {running && (
                <div
                  role="status"
                  className="flex items-center gap-2 text-xs text-muted-foreground"
                >
                  <Loader2 className="size-3 animate-spin" aria-hidden="true" />
                  {t("chat.running")}
                </div>
              )}
            </ConversationContent>
            <ConversationScrollButton
              aria-label={t("chat.latest")}
              title={t("chat.latest")}
              className="bottom-3 size-8 border-border bg-raised"
            />
          </Conversation>
          <PromptInputProvider>
            <Composer running={running} send={send} cancel={cancel} />
          </PromptInputProvider>
        </>
      )}
    </aside>
  );
}
