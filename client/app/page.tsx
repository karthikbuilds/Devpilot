import Link from "next/link";
import { ArrowRight, FolderGit2, MessageSquareCode, Sparkles } from "lucide-react";

import { DevPilotIcon } from "@/components/icons/devpilot-icon";
import { BrandMark } from "@/components/layout/app-shell";
import { ModeToggle } from "@/components/ui/mode-toggle";
import { buttonVariants } from "@/components/ui/button";

import { cn } from "@/lib/utils";
import { getGithubLoginUrl } from "@/lib/api";

export default function HomePage() {
  return (
      <div className="relative min-h-svh overflow-hidden">
        <div className="pointer-events-none absolute inset-0 bg-[radial-gradient(ellipse_at_top,oklch(from_var(--primary)_l_c_h/0.12),transparent_55%)]" />
        <header className="relative z-10 mx-auto flex h-14 w-full max-w-5xl items-center justify-between px-4">
          <BrandMark />
          <div className="flex items-center gap-2">
            <Link
                href="#about"
                className={cn(buttonVariants({ variant: "ghost", size: "sm" }))}
            >
              About
            </Link>
            <ModeToggle />
            <Link
                href="/login"
                className={cn(buttonVariants({ variant: "ghost", size: "sm" }))}
            >
              Sign in
            </Link>
          </div>
        </header>

        <main className="relative z-10 mx-auto flex w-full max-w-5xl flex-col gap-16 px-4 py-16 md:py-24">
          <section className="mx-auto max-w-2xl space-y-6 text-center">
            <div className="mx-auto flex size-14 items-center justify-center rounded-2xl shadow-sm">
              <DevPilotIcon className="size-14 rounded-2xl" />
            </div>
            <div className="space-y-3">
              <h1 className="font-heading text-4xl font-semibold tracking-tight sm:text-5xl">
                DevPilot
              </h1>
              <p className="text-lg text-muted-foreground text-balance">
                Connect GitHub, index any repository, and chat with your codebase
                using retrieval-augmented answers and citations.
              </p>
            </div>
            <div className="flex flex-wrap items-center justify-center gap-3">
              <a
                  href={getGithubLoginUrl()}
                  className={cn(
                      buttonVariants({ size: "lg" }),
                      "inline-flex items-center gap-1.5"
                  )}
              >
                <FolderGit2 className="size-4" />
                Continue with GitHub
                <ArrowRight className="size-4" />
              </a>
              <Link
                  href="/login"
                  className={cn(buttonVariants({ variant: "outline", size: "lg" }))}
              >
                See how it works
              </Link>
            </div>
          </section>

          <section className="grid gap-4 md:grid-cols-3">
            {[
              {
                title: "Connect GitHub",
                body: "OAuth with repo scope for public and private repositories.",
                icon: FolderGit2,
              },
              {
                title: "Index with RAG",
                body: "Chunk and embed your code into Postgres + pgvector.",
                icon: Sparkles,
              },
              {
                title: "Ask anything",
                body: "Get grounded answers with clickable source citations.",
                icon: MessageSquareCode,
              },
            ].map((item) => (
                <div
                    key={item.title}
                    className="rounded-2xl border bg-card/80 p-5 shadow-xs backdrop-blur"
                >
                  <div className="mb-4 flex size-10 items-center justify-center rounded-xl bg-muted">
                    <item.icon className="size-5 text-foreground" />
                  </div>
                  <h2 className="font-medium">{item.title}</h2>
                  <p className="mt-1.5 text-sm text-muted-foreground">{item.body}</p>
                </div>
            ))}
          </section>

          <section
                id="about"
                aria-labelledby="about-heading"
                className="grid gap-8 rounded-3xl border bg-card/70 p-6 shadow-xs backdrop-blur md:grid-cols-[1.2fr_0.8fr] md:p-9"
          >
            <div className="space-y-4">
                <p className="text-sm font-medium text-primary">About DevPilot</p>
                <h2
                    id="about-heading"
                    className="font-heading text-2xl font-semibold tracking-tight sm:text-3xl"
                >
                  Understand the code behind the repository.
                </h2>
                <p className="max-w-2xl text-muted-foreground text-pretty">
                  DevPilot is a GitHub-connected assistant for exploring codebases.
                  It retrieves relevant code before answering, so you can follow
                  citations back to the files behind an answer instead of relying
                  on an ungrounded guess.
                </p>
            </div>
            <div className="space-y-4 rounded-2xl bg-muted/50 p-5">
                <h3 className="font-medium">Built for evolving code</h3>
                <p className="text-sm text-muted-foreground text-pretty">
                  After a repository&apos;s initial index, DevPilot compares file
                  revisions and updates only changed files. Unchanged code keeps
                  its existing embeddings, while removed files are cleared from
                  the index.
                </p>
                <p className="text-sm text-muted-foreground text-pretty">
                  Connect a repository, let the first index complete, then ask
                  questions about its structure, implementation, and behavior.
                </p>
            </div>
          </section>
        </main>
      </div>
  );
}