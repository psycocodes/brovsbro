import { count, eq } from 'drizzle-orm';
import type { FastifyInstance, FastifyReply } from 'fastify';
import type { RouteDeps } from '../../context.js';
import { groupMembers, groups } from '../../db/schema.js';
import { normalizeInviteCode } from '../../lib/crypto.js';

export interface InviteOptions {
  /** Base URL of the web app, used for the fallback link. */
  webAppUrl: string;
}

const CODE_PATTERN = /^[A-HJ-NP-Z2-9]{4,32}$/;

export function escapeHtml(s: string): string {
  return s
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;');
}

interface PageInput {
  title: string;
  description: string;
  heading: string;
  /** Pre-escaped paragraph HTML. */
  body: string;
  /** Pre-escaped action links HTML. */
  actions?: string;
}

function page({ title, description, heading, body, actions = '' }: PageInput): string {
  const t = escapeHtml(title);
  const d = escapeHtml(description);
  return `<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>${t}</title>
<meta name="robots" content="noindex">
<meta property="og:site_name" content="Bro vs Bro">
<meta property="og:type" content="website">
<meta property="og:title" content="${t}">
<meta property="og:description" content="${d}">
<meta name="description" content="${d}">
<style>
body{margin:0;font:16px/1.5 system-ui,sans-serif;background:#111;color:#f4f4f4;display:grid;place-items:center;min-height:100vh}
main{max-width:24rem;padding:2rem 1.25rem;text-align:center}
a.btn{display:block;margin:.75rem 0;padding:.8rem 1rem;border-radius:.6rem;background:#f4f4f4;color:#111;text-decoration:none;font-weight:600}
a.alt{background:transparent;color:#f4f4f4;border:1px solid #666}
</style>
</head>
<body>
<main>
<h1>${escapeHtml(heading)}</h1>
<p>${body}</p>
${actions}
</main>
</body>
</html>
`;
}

/** GET /join/:code: link-preview landing page for group invites. Reveals only name + member count. */
export function registerInviteRoutes(app: FastifyInstance, { ctx }: RouteDeps, opts: InviteOptions): void {
  const webBase = opts.webAppUrl.replace(/\/+$/, '');

  const respond = (reply: FastifyReply, status: number, html: string) =>
    reply
      .status(status)
      .header('content-type', 'text/html; charset=utf-8')
      .header(
        'content-security-policy',
        "default-src 'none'; style-src 'unsafe-inline'; base-uri 'none'; form-action 'none'",
      )
      .header('x-content-type-options', 'nosniff')
      .header('referrer-policy', 'no-referrer')
      .header('cache-control', 'no-cache')
      .send(html);

  const notFoundPage = () =>
    page({
      title: 'Invite not found | Bro vs Bro',
      description: 'This invite link is not valid.',
      heading: 'Invite not found',
      body: 'This invite link is not valid. Ask your friend for a new one.',
    });

  app.get<{ Params: { code: string } }>('/join/:code', async (req, reply) => {
    const code = normalizeInviteCode(req.params.code);
    if (!CODE_PATTERN.test(code)) return respond(reply, 404, notFoundPage());

    const [group] = await ctx.db.select().from(groups).where(eq(groups.inviteCode, code));
    if (!group) return respond(reply, 404, notFoundPage());
    const [members] = await ctx.db
      .select({ n: count() })
      .from(groupMembers)
      .where(eq(groupMembers.groupId, group.id));
    const n = members?.n ?? 0;
    const people = `${n} ${n === 1 ? 'member' : 'members'}`;

    const appLink = `brovsbro://join/${encodeURIComponent(code)}`;
    const webLink = `${webBase}/join/${encodeURIComponent(code)}`;
    return respond(
      reply,
      200,
      page({
        title: `Join ${group.name} on Bro vs Bro`,
        description: `${people}. Play the daily games together and compete.`,
        heading: group.name,
        body: `${escapeHtml(people)}. You are invited to play the daily games together.`,
        actions:
          `<a class="btn" href="${escapeHtml(appLink)}">Open in the app</a>\n` +
          `<a class="btn alt" href="${escapeHtml(webLink)}">Continue in the browser</a>`,
      }),
    );
  });
}
