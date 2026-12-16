import { Languages } from "lucide-react";
import type { ReactNode } from "react";
import { Chat } from "@/chat/chat";
import { Failure } from "@/components/page";
import { BuildIndicator, Glyph, type KnowledgeState } from "@/components/ui/glyph";
import {
  Select,
  SelectContent,
  SelectItem,
  SelectTrigger,
  SelectValue,
} from "@/components/ui/select";
import { activityLabel, useBuildActivity } from "@/lib/build";
import { type Language, language, type MessageKey, setLanguage, t } from "@/lib/i18n";
import { useDomain, useReview, useTasks, useWorkspace } from "@/lib/queries";
import { href, useRoute, type View } from "@/lib/route";
import { BuildView } from "@/views/build";
import { CatalogView } from "@/views/catalog";
import { distinctItems, HomeView } from "@/views/home";
import { QueryView } from "@/views/query";
import { ReviewView } from "@/views/review";

function NavIcon({ children }: { children: ReactNode }) {
  return (
    <svg
      width="16"
      height="16"
      viewBox="0 0 16 16"
      fill="none"
      stroke="currentColor"
      strokeWidth="1.3"
      aria-hidden="true"
      className="shrink-0"
    >
      {children}
    </svg>
  );
}

const NAVIGATION: { view: View; icon: ReactNode }[] = [
  {
    view: "home",
    icon: (
      <NavIcon>
        <path d="M2.5 7 8 2.5 13.5 7v6.5h-11z" />
        <path d="M6.5 13.5V10h3v3.5" />
      </NavIcon>
    ),
  },
  {
    view: "catalog",
    icon: (
      <NavIcon>
        <rect x="2.5" y="2.5" width="11" height="11" rx="1.5" />
        <path d="M2.5 6.5h11M6.5 6.5v7" />
      </NavIcon>
    ),
  },
  {
    view: "review",
    icon: (
      <NavIcon>
        <circle cx="8" cy="8" r="5.5" />
        <path d="M8 5v3.2l2 1.3" />
      </NavIcon>
    ),
  },
  {
    view: "build",
    icon: (
      <NavIcon>
        <path d="M3 4h10M3 8h7M3 12h9" />
      </NavIcon>
    ),
  },
  {
    view: "query",
    icon: (
      <NavIcon>
        <path d="m4.5 5-2.5 3 2.5 3M11.5 5l2.5 3-2.5 3M9 3.5l-2 9" />
      </NavIcon>
    ),
  },
];

const LEGEND: { state: KnowledgeState; label: MessageKey }[] = [
  { state: "machine", label: "state.machine" },
  { state: "human", label: "state.human" },
  { state: "review", label: "state.review" },
  { state: "conflict", label: "state.conflict" },
  { state: "missing", label: "state.missing" },
];

function Header() {
  const domain = useDomain();
  const activity = useBuildActivity();
  const tasks = useTasks();
  const review = useReview();
  const states = tasks.data?.tasks.map((task) => task.status.state) ?? [];
  const remaining = states.filter((state) => state === "created" || state === "running").length;
  const pending = review.data ? distinctItems(review.data.groups).length : null;
  return (
    <header className="col-span-full flex items-center border-b border-border px-5">
      <a
        href={href("home")}
        className="text-[15px] tracking-[-0.01em] whitespace-nowrap text-[#c9ced5] no-underline"
      >
        <b className="font-semibold text-foreground">ScalarDB</b> Analytics Labs
      </a>
      <span className="mx-[18px] h-5 w-px bg-border" aria-hidden="true" />
      <div className="flex min-w-0 items-baseline gap-2">
        <span className="text-xs text-muted-foreground">{t("header.domain")}</span>
        <span className="truncate text-[15px] font-semibold">{domain}</span>
      </div>
      <div className="ml-auto flex min-w-0 items-center gap-[22px] pl-6 text-[13px]">
        <a
          href={href("build")}
          className="flex min-w-0 items-center gap-2 whitespace-nowrap text-muted-foreground no-underline"
        >
          {activity && (
            <>
              <BuildIndicator state={activity.state} />
              <strong className="max-w-[340px] truncate font-medium text-foreground">
                {activityLabel(activity)}
              </strong>
            </>
          )}
          {tasks.data && (
            <>
              {remaining > 0 && (
                <span>
                  {t("header.remaining")}{" "}
                  <span className="font-mono text-foreground">{remaining}</span>
                </span>
              )}
              <span>
                {t("header.succeeded")}{" "}
                <span className="font-mono text-foreground">
                  {states.filter((state) => state === "succeeded").length}
                </span>
              </span>
              <span>
                {t("header.failed")}{" "}
                <span className="font-mono text-destructive">
                  {states.filter((state) => state === "failed").length}
                </span>
              </span>
            </>
          )}
        </a>
        {pending !== null && pending > 0 && (
          <a
            href={href("review")}
            className="flex items-center gap-2 rounded-md border border-awaiting/45 px-2.5 py-[3px] text-awaiting no-underline hover:bg-awaiting/[0.08]"
          >
            <Glyph state="review" />
            {t("state.review")} <span className="font-mono font-medium">{pending}</span>
          </a>
        )}
      </div>
    </header>
  );
}

/** The display language, at the foot of the nav: the current one, and a menu to choose the other. */
function LanguageSwitch() {
  const options: { value: Language; label: string }[] = [
    { value: "en", label: "English" },
    { value: "ja", label: "日本語" },
  ];
  return (
    <Select value={language} onValueChange={(value) => setLanguage(value === "ja" ? "ja" : "en")}>
      <SelectTrigger size="sm" aria-label={t("header.language")} className="w-full text-xs">
        <span className="flex items-center gap-1.5">
          <Languages className="size-3.5 text-muted-foreground" aria-hidden="true" />
          <SelectValue />
        </span>
      </SelectTrigger>
      <SelectContent side="top" align="start">
        {options.map((option) => (
          <SelectItem key={option.value} value={option.value} className="text-xs">
            {option.label}
          </SelectItem>
        ))}
      </SelectContent>
    </Select>
  );
}

function Navigation({ current }: { current: View }) {
  const review = useReview();
  const activity = useBuildActivity();
  const pending = review.data ? distinctItems(review.data.groups).length : 0;
  const snapshot = review.data?.catalogSnapshot.split(":").at(-1);
  return (
    <nav className="flex min-h-0 flex-col gap-0.5 overflow-auto border-r border-border px-3 pt-4 pb-1">
      {NAVIGATION.map(({ view, icon }) => (
        <a
          key={view}
          href={href(view)}
          aria-current={current === view ? "page" : undefined}
          className="relative flex h-9 items-center gap-[11px] rounded-md px-2.5 text-muted-foreground no-underline hover:bg-white/[0.03] hover:text-foreground aria-[current=page]:bg-card aria-[current=page]:font-medium aria-[current=page]:text-foreground aria-[current=page]:before:absolute aria-[current=page]:before:inset-y-2 aria-[current=page]:before:left-0 aria-[current=page]:before:w-0.5 aria-[current=page]:before:rounded-r-sm aria-[current=page]:before:bg-primary aria-[current=page]:before:content-['']"
        >
          {icon}
          {t(`nav.${view}`)}
          {view === "review" && pending > 0 && (
            <span className="ml-auto font-mono text-xs text-awaiting">{pending}</span>
          )}
          {view === "build" && activity?.state === "working" && (
            <svg
              width="8"
              height="8"
              viewBox="0 0 8 8"
              role="img"
              aria-label={activityLabel(activity)}
              className="ml-auto"
            >
              <circle cx="4" cy="4" r="3" fill="#5b9be0" />
            </svg>
          )}
        </a>
      ))}
      <ul
        aria-label={t("nav.legend")}
        className="m-0 mt-auto grid list-none gap-1.5 px-2.5 py-3 text-xs text-ink-2"
      >
        {LEGEND.map(({ state, label }) => (
          <li key={state} className="flex items-center gap-[9px]">
            <span className="flex w-3.5 justify-center">
              <Glyph state={state} />
            </span>
            {t(label)}
          </li>
        ))}
      </ul>
      {snapshot && (
        <div className="border-t border-line-soft px-2.5 pt-3.5 pb-1 text-xs leading-[1.7] text-muted-foreground">
          {t("common.snapshot")}
          <br />
          <span className="font-mono text-ink-2">snapshot {snapshot}</span>
        </div>
      )}
      <div className="px-1 pt-2 pb-3">
        <LanguageSwitch />
      </div>
    </nav>
  );
}

function Page({ view, params }: { view: View; params: Record<string, string> }) {
  switch (view) {
    case "home":
      return <HomeView />;
    case "catalog":
      return <CatalogView params={params} />;
    case "review":
      return <ReviewView params={params} />;
    case "build":
      return <BuildView />;
    case "query":
      return <QueryView />;
    default: {
      const unreachable: never = view;
      return unreachable;
    }
  }
}

export function App() {
  const route = useRoute();
  const workspace = useWorkspace();
  return (
    // The agent pane widens to about 40% of the window while it holds focus or is pinned, never
    // narrower than its normal 384px and leaving the page at least 760px beside the nav.
    <div className="grid h-full grid-cols-[208px_minmax(0,1fr)_384px] grid-rows-[52px_minmax(0,1fr)] transition-[grid-template-columns] duration-200 ease-out has-[>aside[data-expanded=true]]:grid-cols-[208px_minmax(0,1fr)_max(384px,min(42vw,calc(100vw-968px)))] motion-reduce:transition-none">
      <Header />
      <Navigation current={route.view} />
      <main className="min-h-0 overflow-auto px-7 pt-[26px] pb-10">
        {workspace.error ? (
          <Failure error={workspace.error} />
        ) : (
          <Page view={route.view} params={route.params} />
        )}
      </main>
      <Chat agent={workspace.data?.agent ?? null} />
    </div>
  );
}
