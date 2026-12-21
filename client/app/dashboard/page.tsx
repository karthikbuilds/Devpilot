import { AppShell } from "@/components/layout/app-shell";
import {
    Card,
    CardDescription,
    CardHeader,
    CardTitle,
} from "@/components/ui/card";

export default function DashboardPage() {
    return (
        <AppShell
            title="Dashboard"
            description="Your GitHub workspace"
        >
            <main className="mx-auto flex w-full max-w-5xl flex-1 items-center px-6 py-10">
                <Card className="w-full">
                    <CardHeader>
                        <CardTitle>Welcome to DevPilot</CardTitle>
                        <CardDescription>
                            You’re signed in with GitHub. Your workspace is ready.
                        </CardDescription>
                    </CardHeader>
                </Card>
            </main>
        </AppShell>
    );
}