import { Boxes, Database, Hammer, Home, Inbox, type LucideIcon } from "lucide-react";
import { Chat } from "@/chat/chat";
import { Failure } from "@/components/page";
import { t } from "@/lib/i18n";
import { useBuild, useReview, useWorkspace } from "@/lib/queries";
import { href, useRoute, type View } from "@/lib/route";
import { cn } from "@/lib/utils";
import { BuildView } from "@/views/build";
import { CatalogView } from "@/views/catalog";
import { distinctItems, HomeView } from "@/views/home";
import { QueryView } from "@/views/query";
import { ReviewView } from "@/views/review";

const NAVIGATION: {
  heading: "nav.check" | "nav.operate";
  items: { view: View; icon: LucideIcon }[];
}[] = [
  {
    heading: "nav.check",
    items: [
      { view: "home", icon: Home },
      { view: "catalog", icon: Boxes },
      { view: "review", icon: Inbox },
    ],
  },
  {
    heading: "nav.operate",
    items: [
      { view: "build", icon: Hammer },
      { view: "query", icon: Database },
    ],
  },
];

function Header() {
  const workspace = useWorkspace();
  const build = useBuild();
  return (
    <header className="flex h-14 items-center gap-4 border-b border-line px-5">
      <div className="flex items-center gap-2.5 whitespace-nowrap">
        <b className="tracking-wide text-brand">SCALARDB</b>
        <span className="h-4 w-px bg-line-2" />
        <span>Analytics</span>
        <span className="rounded-full bg-labs px-2 py-px text-xs font-bold text-white">Labs</span>
      </div>
      <span className="truncate font-mono text-xs text-muted">{workspace.data?.workspace}</span>
      <a
        href={href("build")}
        className={cn(
          "ml-auto flex items-center gap-1.5 text-xs",
          build.data?.running ? "text-ok" : "text-muted",
        )}
      >
        <span
          className={cn(
            "size-2 rounded-full",
            build.data?.running ? "animate-pulse bg-ok" : "bg-line-2",
          )}
        />
        {build.data?.running ? t("build.running") : t("build.stopped")}
      </a>
    </header>
  );
}

function Navigation({ current }: { current: View }) {
  const review = useReview();
  const pending = review.data ? distinctItems(review.data.groups).length : 0;
  return (
    <nav className="flex flex-col overflow-auto border-r border-line bg-side px-3 py-4">
      {NAVIGATION.map((group) => (
        <div key={group.heading} className="mb-3">
          <h6 className="m-0 mb-1.5 px-2 text-xs font-semibold text-muted">{t(group.heading)}</h6>
          {group.items.map(({ view, icon: Icon }) => (
            <a
              key={view}
              href={href(view)}
              aria-current={current === view ? "page" : undefined}
              className="flex items-center gap-2 rounded-md border-2 border-transparent px-2.5 py-1.5 text-[15px] hover:bg-[#eef1f5] aria-[current=page]:border-brand aria-[current=page]:bg-brand-soft"
            >
              <Icon className="size-4 text-ink-2" />
              {t(`nav.${view}`)}
              {view === "review" && pending > 0 && (
                <span className="ml-auto rounded-full bg-[#f0a500] px-2 text-xs font-bold text-white">
                  {pending}
                </span>
              )}
            </a>
          ))}
        </div>
      ))}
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
    <div className="flex h-full flex-col">
      <Header />
      <div className="grid min-h-0 flex-1 grid-cols-[220px_minmax(0,1fr)_420px]">
        <Navigation current={route.view} />
        <main className="overflow-auto px-8 pt-6 pb-16">
          {workspace.error ? (
            <Failure error={workspace.error} />
          ) : (
            <Page view={route.view} params={route.params} />
          )}
        </main>
        <Chat agent={workspace.data?.agent ?? null} />
      </div>
    </div>
  );
}
