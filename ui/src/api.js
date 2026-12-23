export async function askAgent(message, threadId, hitl = 'off') {
  const headers = { 'Content-Type': 'application/json' };
  const body = { message, hitl };
  if (threadId?.trim()) {
    body.threadId = threadId.trim();
    headers['X-Agent-Thread-Id'] = body.threadId;
  }
  const res = await fetch('/api/agent', {
    method: 'POST',
    headers,
    body: JSON.stringify(body),
  });
  if (!res.ok) {
    const text = await res.text();
    throw new Error(text || `Agent request failed (${res.status})`);
  }
  return res.json();
}

export async function resumeHitl(body) {
  const res = await fetch('/api/agent/hitl/resume', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body),
  });
  if (!res.ok) {
    const text = await res.text();
    throw new Error(text || `HITL resume failed (${res.status})`);
  }
  return res.json();
}

export async function askRag(message) {
  const params = new URLSearchParams({ message });
  const res = await fetch(`/api/rag/chat?${params}`);
  if (!res.ok) {
    const text = await res.text();
    throw new Error(text || `RAG request failed (${res.status})`);
  }
  return res.json();
}