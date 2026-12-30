"use client";

import { Suspense, use } from "react";

import { ChatView } from "@/components/chat/chat-view";
import { RequireAuth } from "@/components/Providers/require-auth";

function ChatPageContent({ params }: {
    params: Promise<{ repoId: string }>;
}) {
    const { repoId } = use(params);

    return (
        <RequireAuth>
            <ChatView repoId={repoId} />
        </RequireAuth>
    );
}

export default function ChatPage({
    params,
}: {
    params: Promise<{ repoId: string }>;
}) {
    return (
        <Suspense
            fallback={
                <div className="flex min-h-svh items-center justify-center text-sm text-muted-foreground">
                    Loading chat…
                </div>
            }
        >
            <ChatPageContent params={params} />
        </Suspense>
    );
}