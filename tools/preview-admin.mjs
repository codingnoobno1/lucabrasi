import http from "node:http";
import fs from "node:fs/promises";
import path from "node:path";
const root = path.resolve("target/ui-preview");
const types = {
  ".html": "text/html; charset=utf-8",
  ".css": "text/css; charset=utf-8",
  ".js": "text/javascript; charset=utf-8",
  ".svg": "image/svg+xml",
  ".jpg": "image/jpeg",
};
const server = http.createServer(async (req, res) => {
  if (req.method !== "GET") {
    res.writeHead(405);
    res.end("Static preview only");
    return;
  }
  try {
    const requested = decodeURIComponent(
      new URL(req.url, "http://127.0.0.1").pathname,
    );
    let file = path.resolve(root, "." + requested);
    if (file !== root && !file.startsWith(root + path.sep)) {
      res.writeHead(403);
      res.end();
      return;
    }
    const stat = await fs.stat(file);
    if (stat.isDirectory()) file = path.join(file, "index.html");
    const data = await fs.readFile(file);
    res.writeHead(200, {
      "Content-Type": types[path.extname(file)] || "application/octet-stream",
      "Cache-Control": "no-store",
    });
    res.end(data);
  } catch {
    res.writeHead(404);
    res.end("Preview not exported. Run Maven with -Dui.preview.export=true.");
  }
});
server.listen(8098, "127.0.0.1", () =>
  console.log("Test-data UI preview: http://127.0.0.1:8098/admin/"),
);
