"use client";

import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useEffect, useRef } from "react";

import { api, type IndexStatusResponse, type Repository } from "@/lib/api";
import { queryKeys } from "@/lib/query-keys";
import { toast } from "@/components/ui/toast";



const INDEXING_POLL_MS = 2000;

function hasIndexingRepos(repos: Repository[] | undefined) {
    return repos?.some((repo) => repo.indexStatus === "INDEXING") ?? false;
}

function updateRepoInListCache(
    queryClient: ReturnType<typeof useQueryClient>,
    repo: Repository
) {
    queryClient.setQueryData<Repository[]>(queryKeys.repos.list(), (current) => {
        if (!current) return current;
        return current.map((item) => (item.id === repo.id ? repo : item));
    });
}

function mergeIndexStatus(repo: Repository, status: IndexStatusResponse): Repository {
    return {
        ...repo,
        indexStatus: status.indexStatus,
        indexedAt: status.indexedAt,
        filesTotal: status.filesTotal,
        filesProcessed: status.filesProcessed,
        chunkCount: status.chunkCount,
        errorMessage: status.errorMessage,
    };
}

export function useRepos() {
    const queryClient = useQueryClient();
    const initialSyncStarted = useRef(false);
    const reposQuery = useQuery({
        queryKey: queryKeys.repos.list(),
        queryFn: async () => {
            return api.listRepos(false);
        },
        staleTime: 30_000,
        refetchInterval: (query) =>
            hasIndexingRepos(query.state.data) ? INDEXING_POLL_MS : false,
        refetchIntervalInBackground: true,
    });

    useEffect(() => {
        if (!reposQuery.isSuccess || initialSyncStarted.current) return;
        initialSyncStarted.current = true;

        void api.listRepos(true)
            .then((repos) => {
                queryClient.setQueryData(queryKeys.repos.list(), repos);
            })
            .catch((error: unknown) => {
                toast.add({
                    title: "Could not check GitHub for updates",
                    description:
                        error instanceof Error ? error.message : "Repository sync failed",
                    type: "error",
                });
            });
    }, [queryClient, reposQuery.isSuccess]);

    return reposQuery;
}

export function useRepository(repoId: string) {
    return useQuery({
        queryKey: queryKeys.repos.detail(repoId),
        queryFn: () => api.getRepo(repoId),
        enabled: Boolean(repoId),
    });
}

export function useIndexStatus(repoId: string, enabled = false) {
    const queryClient = useQueryClient();
    const statusQuery = useQuery({
        queryKey: queryKeys.repos.status(repoId),
        queryFn: () => api.indexStatus(repoId),
        enabled: Boolean(repoId) && enabled,
        refetchInterval: (query) =>
            query.state.data?.indexStatus === "INDEXING" ? 1500 : false,
        refetchIntervalInBackground: true,
    });

    useEffect(() => {
        const status = statusQuery.data;
        if (!status) return;

        queryClient.setQueryData<Repository>(
            queryKeys.repos.detail(repoId),
            (repo) => repo && mergeIndexStatus(repo, status)
        );
        queryClient.setQueryData<Repository[]>(
            queryKeys.repos.list(),
            (repos) =>
                repos?.map((repo) =>
                    repo.id === repoId ? mergeIndexStatus(repo, status) : repo
                )
        );
    }, [queryClient, repoId, statusQuery.data]);

    return statusQuery;
}

export function useStartIndexing() {
    const queryClient = useQueryClient();

    return useMutation({
        mutationFn: (repoId: string) => api.startIndex(repoId),
        onSuccess: (repo) => {
            queryClient.setQueryData(queryKeys.repos.detail(repo.id), repo);
            updateRepoInListCache(queryClient, repo);
            queryClient.setQueryData<IndexStatusResponse>(
                queryKeys.repos.status(repo.id),
                {
                    repositoryId: repo.id,
                    indexStatus: repo.indexStatus,
                    filesTotal: repo.filesTotal,
                    filesProcessed: repo.filesProcessed,
                    chunkCount: repo.chunkCount,
                    indexedAt: repo.indexedAt,
                    errorMessage: repo.errorMessage,
                }
            );
            void queryClient.invalidateQueries({
                queryKey: queryKeys.repos.status(repo.id),
            });
            toast.add({
                title: "Indexing started",
                description: `Indexing ${repo.fullName}…`,
                type: "loading",
            });
        },
        onError: (error: Error) => {
            toast.add({
                title: "Could not start indexing",
                description: error.message,
                type: "error",
            });
        },
    });
}

export function useRefreshRepos() {
    const queryClient = useQueryClient();

    return useMutation({
        mutationFn: () =>
            toast.promise(api.listRepos(true), {
                loading: {
                    title: "Syncing repositories",
                    description: "Fetching the latest repos from GitHub…",
                    type: "loading",
                },
                success: (repos) => ({
                    title: "Sync successful",
                    description: `${repos.length} repositories loaded`,
                    type: "success",
                }),
                error: (error: Error) => ({
                    title: "Sync failed",
                    description:
                        error instanceof Error ? error.message : "Could not sync repositories",
                    type: "error",
                }),
            }),
        onSuccess: (repos) => {
            queryClient.setQueryData(queryKeys.repos.list(), repos);
        },
    });
}

export function getRepoProgress(repo: Pick<
    Repository,
    "filesProcessed" | "filesTotal"
>) {
    if (!repo.filesTotal) return 0;
    return Math.min(100, Math.round((repo.filesProcessed / repo.filesTotal) * 100));
}