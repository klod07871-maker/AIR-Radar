// OralUA proxy for alerts.in.ua (Cloudflare Workers). Token: secret ALERTS_TOKEN.
const UPSTREAM = "https://api.alerts.in.ua/v1/alerts/active.json";

const fail = (status, error) =>
  Response.json({ error }, { status, headers: { "Cache-Control": "no-store" } });

const fixName = v => String(v || "").replace(/ʼ/g, "’").replace("Автономна Республіка Крим", "АР Крим");

function convert(alerts) {
  const rank = { yellow: 1, red: 2 };
  const oblasts = new Map(), raions = new Map();
  const put = (map, key, item) => {
    const old = map.get(key);
    if (!old || (rank[item.level] || 2) > (rank[old.level] || 2)) map.set(key, item);
  };
  for (const a of alerts) {
    if (a.alert_type !== "air_raid" || a.finished_at) continue;
    const level = a.alert_level === "yellow" ? "yellow" : "red";
    const title = fixName(a.location_title), oblast = fixName(a.location_oblast);
    const base = { since: a.started_at, level };
    if (a.location_type === "oblast" || String(a.location_uid) === "31" || String(a.location_uid) === "30") {
      put(oblasts, title, { ...base, name: title, oblast: title });
    } else {
      // hromada / city alerts are shown on their raion: better to over-warn than to miss
      const raion = a.location_type === "raion" ? title : fixName(a.location_raion);
      if (raion) put(raions, oblast + "|" + raion, { ...base, name: raion, oblast });
    }
  }
  return { oblasts: [...oblasts.values()], raions: [...raions.values()] };
}

let cached = null; // { body, at }

const reply = (body, status = 200) =>
  new Response(body, {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": "no-store",
      "Access-Control-Allow-Origin": "*",
    },
  });
const fail = error => reply(JSON.stringify({ error }), 503);

export default {
  async fetch(request, env) {
    if (new URL(request.url).pathname !== "/alerts") return fail("open /alerts");
    if (!env.ALERTS_TOKEN) return fail("ALERTS_TOKEN is not set");
    if (cached && Date.now() - cached.at < 25000) return reply(cached.body);
    let error = "upstream unavailable";
    try {
      const r = await fetch(UPSTREAM, {
        headers: { Authorization: `Bearer ${env.ALERTS_TOKEN.trim()}` },
        signal: AbortSignal.timeout(8000),
      });
      if (r.ok) {
        const data = await r.json();
        if (Array.isArray(data.alerts)) {
          cached = { body: JSON.stringify(convert(data.alerts)), at: Date.now() };
          return reply(cached.body);
        }
        error = "bad upstream answer";
      } else error = "upstream " + r.status;
    } catch {}
    // a very short upstream hiccup is covered by the last answer, anything older is an error
    if (cached && Date.now() - cached.at < 60000) return reply(cached.body);
    return fail(error);
  },
};
