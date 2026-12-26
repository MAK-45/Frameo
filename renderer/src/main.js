import os from "node:os";
import { fileURLToPath } from "node:url";
import { Browser } from "./browser.js";
import { loadScenes } from "./config.js";
import { createServer } from "./server.js";

const port = Number(process.env.PORT ?? 8090);
const scenes = loadScenes(process.env.SCENES ?? fileURLToPath(new URL("../scenes.json", import.meta.url)));
const browser = new Browser();
const server = createServer(scenes, browser);

server.listen(port, () => {
  const address = Object.values(os.networkInterfaces()).flat().find((it) => it.family === "IPv4" && !it.internal)?.address;
  console.log(`Aperçu des scènes : http://localhost:${port}/`);
  console.log("À saisir dans le cadre, écran « Flux distant » :");
  for (const name of scenes.keys()) console.log(`  http://${address ?? "<adresse de ce PC>"}:${port}/flux/${name}`);
});

server.on("error", (error) => {
  console.error(error.code === "EADDRINUSE" ? `Le port ${port} est déjà pris. Essaie PORT=8091 npm start` : error.message);
  process.exit(1);
});

for (const signal of ["SIGINT", "SIGTERM"]) {
  process.once(signal, async () => {
    server.close();
    server.closeAllConnections();
    await browser.close();
    process.exit(0);
  });
}
