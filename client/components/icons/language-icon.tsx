import { Code2 } from "lucide-react";
import {
    SiC,
    SiClojure,
    SiCplusplus,
    SiDart,
    SiElixir,
    SiGo,
    SiGraphql,
    SiHaskell,
    SiHtml5,
    SiJavascript,
    SiJson,
    SiKotlin,
    SiLua,
    SiMarkdown,
    SiPhp,
    SiPerl,
    SiPython,
    SiRuby,
    SiRust,
    SiScala,
    SiShell,
    SiSwift,
    SiTypescript,
    SiYaml,
} from "react-icons/si";
import { FaCss3, FaJava } from "react-icons/fa6";
import type { IconType } from "react-icons";

export { DevPilotIcon, DevPilotLogo } from "@/components/icons/devpilot-icon";

const iconSizes = {
    sm: "size-3",
    md: "size-4",
    lg: "size-5",
} as const;

const languageIcons: Record<string, { Icon: IconType; color: string }> = {
    c: { Icon: SiC, color: "#A8B9CC" },
    "c++": { Icon: SiCplusplus, color: "#00599C" },
    clojure: { Icon: SiClojure, color: "#5881D8" },
    css: { Icon: FaCss3, color: "#1572B6" },
    dart: { Icon: SiDart, color: "#0175C2" },
    elixir: { Icon: SiElixir, color: "#4B275F" },
    go: { Icon: SiGo, color: "#00ADD8" },
    graphql: { Icon: SiGraphql, color: "#E10098" },
    haskell: { Icon: SiHaskell, color: "#5D4F85" },
    html: { Icon: SiHtml5, color: "#E34F26" },
    java: { Icon: FaJava, color: "#F89820" },
    javascript: { Icon: SiJavascript, color: "#F7DF1E" },
    json: { Icon: SiJson, color: "#000000" },
    kotlin: { Icon: SiKotlin, color: "#7F52FF" },
    lua: { Icon: SiLua, color: "#2C2D72" },
    markdown: { Icon: SiMarkdown, color: "#083FA1" },
    perl: { Icon: SiPerl, color: "#39457E" },
    php: { Icon: SiPhp, color: "#777BB4" },
    python: { Icon: SiPython, color: "#3776AB" },
    ruby: { Icon: SiRuby, color: "#CC342D" },
    rust: { Icon: SiRust, color: "#000000" },
    scala: { Icon: SiScala, color: "#DC322F" },
    shell: { Icon: SiShell, color: "#4EAA25" },
    swift: { Icon: SiSwift, color: "#F05138" },
    typescript: { Icon: SiTypescript, color: "#3178C6" },
    yaml: { Icon: SiYaml, color: "#CB171E" },
};

export function LanguageIcon({
    language,
    size = "md",
}: {
    language: string | null;
    size?: keyof typeof iconSizes;
}) {
    const languageIcon = languageIcons[language?.trim().toLowerCase() ?? ""];
    const Icon = languageIcon?.Icon ?? Code2;

    return (
        <Icon
            aria-hidden="true"
            className={iconSizes[size]}
            style={languageIcon ? { color: languageIcon.color } : undefined}
        />
    );
}

export function getLanguageLabel(language: string | null) {
    return language?.trim() || "Unknown";
}
