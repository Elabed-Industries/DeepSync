// Runs only in the optional local browser preview. Never stores keys or personal data.
(() => {
  let data = "{}";
  const unsupported = () =>
    window.alert(
      document.documentElement.lang === "ar"
        ? "الميزة دي في نسخة أندرويد."
        : "This feature needs the Android app.",
    );
  window.Device = {
    preview: true,
    enabled: () => true,
    notifyAccess: unsupported,
    hasKey: () => false,
    share: () => "",
    load: () => data,
    store: (s) => {
      data = s;
      return true;
    },
    action(op, value) {
      if (op === "document") {
        const input = document.createElement("input");
        input.type = "file";
        input.accept = ".txt,.md,.csv,.json,.jsonl";
        input.onchange = async () => {
          const file = input.files[0];
          if (!file) return;
          if (file.size > 120000) return receive("error", "invalid-file");
          const text = await file.text();
          if (text.length > 30000 || text.includes("\0"))
            return receive("error", "invalid-file");
          receive("document", text);
        };
        input.click();
        return;
      }
      if (op === "file" || op === "export") {
        const link = document.createElement("a");
        link.href = URL.createObjectURL(
          new Blob([value], { type: "text/plain" }),
        );
        link.download = "DeepSync-report.txt";
        link.click();
        setTimeout(() => URL.revokeObjectURL(link.href), 10000);
        return;
      }
      if (op === "search" || op === "map") {
        window.open(
          (op === "search"
            ? "https://www.google.com/search?q="
            : "https://www.google.com/maps/search/?api=1&query=") +
            encodeURIComponent(value),
          "_blank",
          "noopener,noreferrer",
        );
        return;
      }
      if (op === "stop" || op === "discard") return;
      unsupported();
    },
  };
})();
