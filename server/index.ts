import { loadEnvFile } from './env.js';
import { createApp } from './app.js';

loadEnvFile();

async function main(): Promise<void> {
  const instance = await createApp();
  const { app, config, seed, close } = instance;
  const server = app.listen(config.port, config.host, () => {
    console.log(
      `[server] OneClick Location Finder listening on http://${config.host}:${config.port} (${config.nodeEnv})`,
    );
    if (seed.seeded) {
      console.log(
        `[server] Initial Super Admin "${seed.adminUsername}" was created with a forced password change. Sign in and choose a new password before continuing.`,
      );
    }
    if (!config.isProduction) {
      console.log(
        '[server] Development mode: cookies are not marked Secure. Set NODE_ENV=production and a strong DEFAULT_ADMIN_PASSWORD before deploying.',
      );
    }
  });

  let shuttingDown = false;
  const shutdown = (signal: string) => {
    if (shuttingDown) return;
    shuttingDown = true;
    console.log(`[server] ${signal} received, shutting down…`);
    server.close(() => {
      close();
      process.exit(0);
    });
    setTimeout(() => {
      close();
      process.exit(0);
    }, 5000).unref();
  };

  process.on('SIGINT', () => shutdown('SIGINT'));
  process.on('SIGTERM', () => shutdown('SIGTERM'));
}

main().catch((error: unknown) => {
  const message = error instanceof Error ? error.message : 'Unknown startup error';
  console.error(`[server] Failed to start: ${message}`);
  process.exit(1);
});
