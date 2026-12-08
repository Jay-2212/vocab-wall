export interface Env {
  DB: D1Database;
  /** Bearer token, set only via `wrangler secret put MCP_TOKEN`. */
  MCP_TOKEN?: string;
}
