// Proxy for alerts.in.ua. The token lives only in the ALERTS_TOKEN env variable.
// The CDN keeps one answer for 25 s, so upstream sees only a few requests per minute.
const UPSTREAM = "https://api.alerts.in.ua/v1/alerts/active.json";

const fail = (status, error) =>
  Response.json({ error }, { status, headers: { "Cache-Control": "no-store" } });

const fixName = v => String(v || "").replace(/ʼ/g, "’").replace("Автономна Республіка Крим", "АР Крим");

export function convert(alerts) {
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

export default async () => {
  const token = Netlify.env.get("ALERTS_TOKEN");
  if (!token) return fail(503, "ALERTS_TOKEN is not set");
  try {
    const r = await fetch(UPSTREAM, {
      headers: { Authorization: `Bearer ${token.trim()}` },
      signal: AbortSignal.timeout(8000),
    });
    if (!r.ok) return fail(502, "upstream " + r.status);
    const data = await r.json();
    if (!Array.isArray(data.alerts)) return fail(502, "bad upstream answer");
    return Response.json(convert(data.alerts), {
      headers: {
        "Cache-Control": "public, max-age=0, must-revalidate",
        "Netlify-CDN-Cache-Control": "public, durable, max-age=25",
        "Access-Control-Allow-Origin": "*",
      },
    });
  } catch {
    return fail(502, "upstream unavailable");
  }
};

export const config = { path: "/alerts" };
