export async function onRequest({ request }) {
  const incoming = new URL(request.url);
  const upstream = "https://tinytoes-management-api.tinytoes-preschool.workers.dev" + incoming.pathname + incoming.search;
  const headers = new Headers();
  for (const [key, value] of request.headers) {
    const lower = key.toLowerCase();
    if (lower !== "host" && lower !== "content-length") headers.set(key, value);
  }
  const init = { method: request.method, headers, redirect: "manual" };
  if (request.method !== "GET" && request.method !== "HEAD") init.body = request.body;
  const response = await fetch(upstream, init);
  return new Response(response.body, {
    status: response.status,
    statusText: response.statusText,
    headers: response.headers
  });
}
