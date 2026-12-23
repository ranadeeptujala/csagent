export async function askAgent(message, threadId, hitl = 'off') {
  const params = new URLSearchParams({ message, hitl });
  if (threadId?.trim()) {
    params.set('threadId', threadId.trim());
  }
  const res = await fetch(`/api/agent?${params}`);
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