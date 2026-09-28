export function downloadReportFile(name: string, extension: "csv" | "xlsx" | "pdf", blob: Blob): void {
  const url = URL.createObjectURL(blob);
  const link = document.createElement("a");
  link.href = url;
  link.download = `29harf-${name}-${new Date().toISOString().replaceAll(":", "-")}.${extension}`;
  document.body.appendChild(link);
  try {
    link.click();
  } finally {
    link.remove();
    window.setTimeout(() => URL.revokeObjectURL(url), 30_000);
  }
}
