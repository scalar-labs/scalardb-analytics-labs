import { useEffect, useState } from "react";

export type View = "home" | "catalog" | "review" | "build" | "query";

export type Route = { view: View; params: Record<string, string> };

const VIEWS: readonly View[] = ["home", "catalog", "review", "build", "query"];

function parse(): Route {
  const [path = "", search = ""] = location.hash.replace(/^#\/?/, "").split("?");
  const view = VIEWS.find((candidate) => candidate === path) ?? "home";
  return { view, params: Object.fromEntries(new URLSearchParams(search)) };
}

export function href(view: View, params: Record<string, string | undefined> = {}): string {
  const search = new URLSearchParams();
  for (const [name, value] of Object.entries(params)) {
    if (value) search.set(name, value);
  }
  const text = search.toString();
  return `#/${view}${text ? `?${text}` : ""}`;
}

export function useRoute(): Route {
  const [route, setRoute] = useState(parse);
  useEffect(() => {
    const changed = () => setRoute(parse());
    window.addEventListener("hashchange", changed);
    return () => window.removeEventListener("hashchange", changed);
  }, []);
  return route;
}
