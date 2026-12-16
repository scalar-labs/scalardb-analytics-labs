import { useQuery } from "@tanstack/react-query";
import {
  api,
  type BuildStatus,
  type BuildTask,
  query,
  type Review,
  type RootLevel,
  type SemanticRead,
  type Source,
  type WorkspaceInfo,
} from "./api";

export function useWorkspace() {
  return useQuery({
    queryKey: ["workspace"],
    queryFn: () => api<WorkspaceInfo>("web-workspace", "GET", "/api/workspace"),
    staleTime: Number.POSITIVE_INFINITY,
  });
}

/** The whole catalog with unconfirmed knowledge: every table unit below the root. */
export function useCatalog() {
  return useQuery({
    queryKey: ["catalog"],
    queryFn: () =>
      api<SemanticRead<RootLevel>>(
        "semantic-read",
        "GET",
        `/api/semantic/read${query({ recursive: "true", unconfirmed: "true" })}`,
      ),
    refetchInterval: 10_000,
  });
}

export function useReview() {
  return useQuery({
    queryKey: ["review"],
    queryFn: () => api<Review>("semantic-review", "GET", "/api/semantic/review"),
    refetchInterval: 10_000,
  });
}

export function useSources() {
  return useQuery({
    queryKey: ["sources"],
    queryFn: () => api<{ sources: Source[] }>("sources", "GET", "/api/sources"),
  });
}

export function useBuild() {
  return useQuery({
    queryKey: ["build"],
    queryFn: () => api<BuildStatus>("web-build-status", "GET", "/api/build"),
    refetchInterval: 3_000,
  });
}

export function useTasks(enabled = true) {
  return useQuery({
    queryKey: ["tasks"],
    queryFn: () => api<{ tasks: BuildTask[] }>("build-tasks", "GET", "/api/semantic/tasks"),
    refetchInterval: 3_000,
    enabled,
  });
}
