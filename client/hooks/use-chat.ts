"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";

import { toast } from "@/components/ui/toast";
import { api, type ChatMessage } from "@/lib/api";
import { queryKeys } from "@/lib/query-keys";
import { streamChatMessage } from "@/lib/stream-chat";

export function useChatSessions(repositoryId: string, enabled = true) {
    return useQuery({
        queryKey: queryKeys.chat.sessions(repositoryId),
        queryFn: () => api.listSessions(repositoryId),
        enabled: Boolean(repositoryId) && enabled,
    });
}

export function useCreateChatSession(repositoryId: string) {
    const queryClient = useQueryClient();

    return useMutation({
        mutationFn: (title?: string) => api.createSession(repositoryId, title),
        onSuccess: () => {
            void queryClient.invalidateQueries({
                queryKey: queryKeys.chat.sessions(repositoryId),
            });
        },
    });
}

export function useChatMessages(sessionId: string | null) {
    return useQuery({
        queryKey: queryKeys.chat.messages(sessionId ?? ""),
        queryFn: () => {
            if (!sessionId) {
                throw new Error("A chat session is required to load messages");
            }
            return api.getMessages(sessionId);
        },
        enabled: Boolean(sessionId),
    });
}

export function useStreamChat(sessionId: string | null) {
    const queryClient = useQueryClient();
    const controllerRef = useRef<AbortController | null>(null);
    const [streamText, setStreamText] = useState("");
    const [streaming, setStreaming] = useState(false);

    useEffect(() => {
        return () => controllerRef.current?.abort();
    }, [sessionId]);

    const stop = useCallback(() => {
        controllerRef.current?.abort();
    }, []);

    const send = useCallback(
        async (content: string) => {
            if (!sessionId || !content.trim() || controllerRef.current) return;

            const controller = new AbortController();
            const messageKey = queryKeys.chat.messages(sessionId);
            controllerRef.current = controller;
            setStreaming(true);
            setStreamText("");

            const appendMessage = (message: ChatMessage) => {
                queryClient.setQueryData<ChatMessage[]>(messageKey, (messages) => {
                    if (!messages || messages.some(({ id }) => id === message.id)) {
                        return messages;
                    }
                    return [...messages, message];
                });
            };

            try {
                await streamChatMessage(sessionId, content, {
                    signal: controller.signal,
                    onUserMessage: appendMessage,
                    onToken: (token) =>
                        setStreamText((currentText) => currentText + token),
                    onAssistantMessage: appendMessage,
                });
            } catch (error) {
                if (!(error instanceof DOMException && error.name === "AbortError")) {
                    toast.add({
                        title: "Could not send message",
                        description:
                            error instanceof Error ? error.message : "Chat request failed",
                        type: "error",
                    });
                }
            } finally {
                if (controllerRef.current === controller) {
                    controllerRef.current = null;
                    setStreaming(false);
                    setStreamText("");
                }
                void queryClient.invalidateQueries({ queryKey: messageKey });
            }
        },
        [queryClient, sessionId]
    );

    return { send, stop, streaming, streamText };
}
