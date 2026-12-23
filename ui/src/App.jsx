import { useEffect, useRef, useState } from 'react';
import { askAgent, askRag, resumeHitl } from './api.js';
import './App.css';

const WELCOME_TEXT =
  'Disconnects, billing, runbooks, logs, and balance only — not general trivia. Complete each step and approve the answer before send.';

const EXAMPLE_TICKETS = [
  {
    label: 'Mid-match dropout',
    text: 'They were playing ranked and got sent to the lobby with no error code. Can we see telemetry for what happened?',
  },
  {
    label: 'Wallet check',
    text: 'Support says the player claims a purchase did not credit — how much is on their account right now?',
  },
  {
    label: 'Billing runbook',
    text: 'We have a card dispute on a gem pack from yesterday — what steps should support take?',
  },
  {
    label: 'Logs investigation',
    text: 'Player reports lag then a freeze; need recent service logs before we promise a reconnect window.',
  },
  {
    label: 'Open-ended',
    text: 'New inbound chat — player is upset but has not explained the issue yet. Help me decide what to ask first.',
  },
];

const WIZARD_STEPS = [
  { id: 1, label: 'Context' },
  { id: 2, label: 'HITL' },
  { id: 3, label: 'Question' },
  { id: 4, label: 'Approve' },
  { id: 5, label: 'Sent' },
];

const HITL_STORAGE_KEY = 'csagent.hitlMode';
const WIZARD_STEP_KEY = 'csagent.wizardStep';

function buildOutboundMessage(playerId, gameId, userText) {
  const text = userText?.trim() || 'Help with this ticket.';
  const parts = [text];
  if (playerId?.trim()) {
    parts.push(`playerId=${playerId.trim()}`);
  }
  if (gameId?.trim()) {
    parts.push(`gameId=${gameId.trim()}`);
  }
  return parts.join(' ').trim();
}

function nextId() {
  return `${Date.now()}-${Math.random().toString(36).slice(2, 8)}`;
}

const THREAD_STORAGE_KEY = 'csagent.threadId';

export default function App() {
  const [playerId, setPlayerId] = useState('');
  const [gameId, setGameId] = useState('');
  const [threadId, setThreadId] = useState(() => {
    try {
      return localStorage.getItem(THREAD_STORAGE_KEY) || '';
    } catch {
      return '';
    }
  });
  const [hitlMode, setHitlMode] = useState(() => {
    try {
      return localStorage.getItem(HITL_STORAGE_KEY) || 'full';
    } catch {
      return 'full';
    }
  });
  const [useRagOnly, setUseRagOnly] = useState(false);
  const [draft, setDraft] = useState('');
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');
  const [wizardStep, setWizardStep] = useState(() => {
    try {
      const raw = localStorage.getItem(WIZARD_STEP_KEY);
      const n = raw ? Number.parseInt(raw, 10) : 1;
      return Number.isFinite(n) && n >= 1 && n <= 5 ? n : 1;
    } catch {
      return 1;
    }
  });
  const [messages, setMessages] = useState([
    {
      id: 'welcome',
      role: 'system',
      text: WELCOME_TEXT,
    },
  ]);
  const [pendingHitl, setPendingHitl] = useState(null);
  const [editedReply, setEditedReply] = useState('');
  const [lastSentReply, setLastSentReply] = useState('');
  const chatEndRef = useRef(null);

  useEffect(() => {
    const trimmed = threadId?.trim();
    if (!trimmed) {
      return;
    }
    try {
      localStorage.setItem(THREAD_STORAGE_KEY, trimmed);
    } catch {
      /* storage unavailable */
    }
  }, [threadId]);

  useEffect(() => {
    try {
      localStorage.setItem(HITL_STORAGE_KEY, hitlMode);
    } catch {
      /* ignore */
    }
  }, [hitlMode]);

  useEffect(() => {
    try {
      localStorage.setItem(WIZARD_STEP_KEY, String(wizardStep));
    } catch {
      /* ignore */
    }
  }, [wizardStep]);

  const scrollToBottom = () => {
    requestAnimationFrame(() => chatEndRef.current?.scrollIntoView({ behavior: 'smooth' }));
  };

  const appendMessage = (msg) => {
    setMessages((prev) => [...prev, msg]);
    scrollToBottom();
  };

  const advanceAfterFinalReply = (replyText, { maxedOut = false } = {}) => {
    setLastSentReply(
      maxedOut
        ? `${replyText ?? ''}\n\n(No further automatic retries — limit reached.)`
        : (replyText ?? ''),
    );
    setPendingHitl(null);
    setWizardStep(5);
  };

  const applyAgentResult = (payload, outbound) => {
    if (payload.threadId) {
      setThreadId(payload.threadId);
    }

    if (payload.rejectAttempt != null && payload.maxRejectRetries != null) {
      appendMessage({
        id: nextId(),
        role: 'system',
        text: `Rejected — re-running agent / runbook search (attempt ${payload.rejectAttempt} of ${payload.maxRejectRetries})…`,
      });
    }

    if (payload.status === 'awaiting_approval') {
      setWizardStep(4);
      setPendingHitl({ type: 'tool', payload, outbound });
      setEditedReply('');
      appendMessage({
        id: nextId(),
        role: 'hitl',
        kind: 'tool',
        label: payload.label,
        toolName: payload.toolName,
      });
      return;
    }
    if (payload.status === 'awaiting_reply_review') {
      setWizardStep(4);
      const draftReply = payload.reply ?? '';
      setPendingHitl({ type: 'reply', payload, outbound });
      setEditedReply(draftReply);
      appendMessage({
        id: nextId(),
        role: 'hitl',
        kind: 'reply',
        text: draftReply,
      });
      return;
    }

    const replyText = payload.reply ?? JSON.stringify(payload);
    setPendingHitl(null);
    appendMessage({
      id: nextId(),
      role: 'assistant',
      text: replyText,
    });
  };

  async function sendQuery(userText) {
    const text = userText?.trim();
    if (!text || loading || wizardStep !== 3) {
      return;
    }
    if (useRagOnly && hitlMode !== 'off') {
      setError('RAG-only skips agent HITL. Turn off RAG-only or set HITL to Off.');
      return;
    }
    setError('');
    const outbound = buildOutboundMessage(playerId, gameId, text);
    appendMessage({ id: nextId(), role: 'user', text });
    setDraft('');
    setLoading(true);
    try {
      if (useRagOnly) {
        setWizardStep(4);
        const payload = await askRag(outbound);
        const replyText = payload.reply ?? payload.answer ?? '';
        appendMessage({
          id: nextId(),
          role: 'assistant',
          text: replyText,
        });
        advanceAfterFinalReply(replyText);
      } else {
        const payload = await askAgent(outbound, threadId, hitlMode);
        applyAgentResult(payload, outbound);
        if (payload.status === 'completed') {
          advanceAfterFinalReply(payload.reply);
        } else {
          setWizardStep(4);
        }
      }
    } catch (err) {
      setError(err.message || 'Request failed. Is /api reachable (port-forward or gateway on :8090)?');
      appendMessage({
        id: nextId(),
        role: 'error',
        text: err.message || 'Request failed.',
      });
      setWizardStep(3);
    } finally {
      setLoading(false);
    }
  }

  async function hitlResume(decision, phase) {
    if (!pendingHitl?.payload?.threadId) {
      return;
    }
    setLoading(true);
    setError('');
    try {
      const payload = await resumeHitl({
        threadId: pendingHitl.payload.threadId,
        decision,
        phase,
        message: pendingHitl.outbound,
        hitlMode,
        editedReply: phase === 'reply' ? editedReply : undefined,
      });
      applyAgentResult(payload, pendingHitl.outbound);
      if (payload.status === 'completed') {
        const finalReply =
          phase === 'reply' && decision === 'APPROVED'
            ? (editedReply?.trim() || payload.reply)
            : payload.reply;
        const maxedOut =
          decision === 'REJECTED' &&
          payload.rejectAttempt != null &&
          payload.rejectAttempt > payload.maxRejectRetries;
        advanceAfterFinalReply(finalReply, { maxedOut });
      }
    } catch (err) {
      setError(err.message || 'HITL resume failed');
    } finally {
      setLoading(false);
    }
  }

  function startNewConversation() {
    setThreadId('');
    setPendingHitl(null);
    setEditedReply('');
    setLastSentReply('');
    setWizardStep(1);
    try {
      localStorage.removeItem(THREAD_STORAGE_KEY);
    } catch {
      /* ignore */
    }
    clearChat();
  }

  function clearChat() {
    setMessages([
      { id: 'welcome', role: 'system', text: 'Chat cleared. ' + WELCOME_TEXT },
    ]);
    setPendingHitl(null);
    setError('');
    if (wizardStep > 3) {
      setWizardStep(3);
    }
  }

  const pendingBlocksNav = Boolean(pendingHitl) && wizardStep === 4;

  function goNextWizardStep() {
    if (pendingBlocksNav) {
      return;
    }
    setWizardStep((s) => Math.min(5, s + 1));
  }

  function goBackWizardStep() {
    if (pendingBlocksNav || wizardStep <= 1 || wizardStep === 4) {
      return;
    }
    setWizardStep((s) => Math.max(1, s - 1));
  }

  const showComposer = wizardStep === 3;
  const showReview = wizardStep === 4;
  const showSent = wizardStep === 5;

  const shellClass = `app-shell${showReview || showSent ? ' app-shell--wide' : ''}`;

  return (
    <div className={shellClass}>
      <header className="header">
        <span className="live-dot" aria-hidden />
        <div className="header-main">
          <p className="eyebrow">csagent</p>
          <h1>Support questionnaire</h1>
          <p className="subtitle">Context → review settings → ask → approve → send</p>
          {loading && (
            <p className="header-status busy" role="status">
              Agent working…
            </p>
          )}
          <WizardSteps current={wizardStep} pendingApprove={pendingBlocksNav} />
        </div>
      </header>

      {!showReview && !showSent && (
        <aside className="controls card">
          {wizardStep === 1 && (
            <>
              <h2 className="panel-head">Player context</h2>
              <p className="panel-sub">Optional IDs are added to the ticket for balance and log tools.</p>
              <ContextFields playerId={playerId} setPlayerId={setPlayerId} gameId={gameId} setGameId={setGameId} />
              <WizardNav onBack={goBackWizardStep} onNext={goNextWizardStep} backDisabled nextLabel="Continue" />
            </>
          )}
          {wizardStep === 2 && (
            <>
              <h2 className="panel-head">Human review</h2>
              <p className="panel-sub">
                Recommended: <strong>Full</strong> — approve sensitive tools and the final reply (up to 4 rejects).
              </p>
              <HitlFields
                hitlMode={hitlMode}
                setHitlMode={setHitlMode}
                threadId={threadId}
                setThreadId={setThreadId}
                useRagOnly={useRagOnly}
                setUseRagOnly={setUseRagOnly}
              />
              <button
                type="button"
                className="btn ghost new-thread-btn"
                disabled={loading}
                onClick={startNewConversation}
              >
                New conversation
              </button>
              <WizardNav onBack={goBackWizardStep} onNext={goNextWizardStep} nextLabel="Continue" />
            </>
          )}
          {wizardStep === 3 && (
            <>
              <h2 className="panel-head">Example tickets</h2>
              <p className="panel-sub">Or write your own in the composer on the right.</p>
              <ExampleTickets examples={EXAMPLE_TICKETS} disabled={loading} onPick={(text) => sendQuery(text)} />
              <WizardNav onBack={goBackWizardStep} onNext={null} nextDisabled hideNext />
            </>
          )}
        </aside>
      )}

      <main className={`chat card ${showSent ? 'chat-sent' : ''}`}>
        {loading && (
          <div className="loading-bar" aria-hidden>
            <span />
          </div>
        )}

        {showSent && (
          <div className="sent-panel">
            <p className="context-heading">Approved reply</p>
            <pre className="bubble-text sent-reply">{lastSentReply || '—'}</pre>
            <button type="button" className="btn primary full-width" onClick={startNewConversation}>
              Next ticket
            </button>
          </div>
        )}

        {showReview && (
          <p className="step-banner" role="status">
            {pendingHitl ? 'Review required — approve or reject below.' : 'Waiting for agent…'}
          </p>
        )}
        {showSent && <p className="step-banner step-banner--success">Ticket complete.</p>}

        {wizardStep < 3 && !showReview && !showSent && (
          <div className="chat-mini">Conversation appears here from step 3 onward.</div>
        )}

        <div className={`chat-log${wizardStep < 3 && !showReview && !showSent ? ' chat-log--hidden' : ''}`}>
          {messages.map((m) => (
            <MessageBubble key={m.id} message={m} />
          ))}
          {showReview && pendingHitl?.type === 'tool' && (
            <HitlToolBar
              label={pendingHitl.payload.label}
              toolName={pendingHitl.payload.toolName}
              onApprove={() => hitlResume('APPROVED', 'tool')}
              onReject={() => hitlResume('REJECTED', 'tool')}
              loading={loading}
            />
          )}
          {showReview && pendingHitl?.type === 'reply' && (
            <ReplyEditBar
              value={editedReply}
              onChange={setEditedReply}
              onApprove={() => hitlResume('APPROVED', 'reply')}
              onReject={() => hitlResume('REJECTED', 'reply')}
              loading={loading}
            />
          )}
          <div ref={chatEndRef} />
        </div>

        {error && <p className="error banner-error">{error}</p>}

        {showComposer && (
          <form
            className="composer"
            onSubmit={(e) => {
              e.preventDefault();
              sendQuery(draft);
            }}
          >
            <textarea
              value={draft}
              onChange={(e) => setDraft(e.target.value)}
              placeholder="Example: Customer dropped from match 2626 and wants to know if logs show a timeout…"
              rows={2}
              disabled={loading}
            />
            <div className="composer-actions">
              <button type="button" className="btn ghost" onClick={clearChat} disabled={loading}>
                Clear
              </button>
              <button type="submit" className="btn primary" disabled={loading || !draft.trim()}>
                {loading ? 'Thinking…' : 'Ask agent → Approve'}
              </button>
            </div>
          </form>
        )}

        {showReview && pendingBlocksNav && (
          <p className="wizard-hint meta-inline">Approve or reject to continue to Sent.</p>
        )}
      </main>
    </div>
  );
}

function WizardSteps({ current, pendingApprove }) {
  return (
    <ol className="wizard-steps" aria-label="Questionnaire steps">
      {WIZARD_STEPS.map((step) => {
        const done = step.id < current;
        const active = step.id === current;
        const locked = pendingApprove && step.id > 4;
        let className = 'wizard-step';
        if (done) className += ' done';
        if (active) className += ' active';
        if (locked) className += ' locked';
        return (
          <li key={step.id} className={className} aria-current={active ? 'step' : undefined}>
            <span className="wizard-step-num">{step.id}</span>
            <span className="wizard-step-label">{step.label}</span>
          </li>
        );
      })}
    </ol>
  );
}

function WizardNav({ onBack, onNext, backDisabled, nextDisabled, hideNext, nextLabel = 'Next' }) {
  return (
    <div className="wizard-nav">
      <button type="button" className="btn ghost" disabled={backDisabled} onClick={onBack}>
        Back
      </button>
      {!hideNext && (
        <button type="button" className="btn primary" disabled={nextDisabled} onClick={onNext}>
          {nextLabel}
        </button>
      )}
    </div>
  );
}

function ContextFields({ playerId, setPlayerId, gameId, setGameId }) {
  return (
    <div className="controls-grid">
      <label>
        Player ID
        <input
          value={playerId}
          onChange={(e) => setPlayerId(e.target.value)}
          placeholder="e.g. P-10001"
          autoComplete="off"
        />
      </label>
      <label>
        Game ID
        <input
          value={gameId}
          onChange={(e) => setGameId(e.target.value)}
          placeholder="e.g. 2626"
          autoComplete="off"
        />
      </label>
    </div>
  );
}

function HitlFields({ hitlMode, setHitlMode, threadId, setThreadId, useRagOnly, setUseRagOnly }) {
  return (
    <>
      <div className="controls-grid">
        <label>
          HITL
          <select value={hitlMode} onChange={(e) => setHitlMode(e.target.value)} disabled={useRagOnly}>
            <option value="off">Off — tools auto-run</option>
            <option value="tools">Tools — approve balance &amp; logs</option>
            <option value="reply">Reply — review draft answer</option>
            <option value="full">Full — tools + reply (recommended)</option>
          </select>
        </label>
        <label>
          Thread
          <input
            value={threadId}
            onChange={(e) => setThreadId(e.target.value)}
            placeholder="auto"
            autoComplete="off"
            maxLength={128}
          />
        </label>
      </div>
      <label className="checkbox-row">
        <input type="checkbox" checked={useRagOnly} onChange={(e) => setUseRagOnly(e.target.checked)} />
        RAG only (skips agent HITL)
      </label>
    </>
  );
}

const ROLE_LABELS = {
  user: 'You',
  assistant: 'Agent',
  system: 'Note',
  error: 'Error',
  hitl: 'Review',
};

function MessageBubble({ message }) {
  const role = message.role;
  let className = 'bubble system';
  if (role === 'user') className = 'bubble user';
  if (role === 'assistant') className = 'bubble assistant';
  if (role === 'error') className = 'bubble error';
  if (role === 'hitl') className = 'bubble hitl';

  return (
    <article className={className} data-role={role}>
      <span className="bubble-role">{ROLE_LABELS[role] ?? role}</span>
      {role === 'hitl' && message.kind === 'tool' && (
        <>
          <p className="bubble-text">{message.label}</p>
          <p className="meta-inline">{message.toolName}</p>
        </>
      )}
      {role === 'hitl' && message.kind === 'reply' && <pre className="bubble-text">{message.text}</pre>}
      {message.text && role !== 'hitl' && <pre className="bubble-text">{message.text}</pre>}
    </article>
  );
}

function ExampleTickets({ examples, disabled, onPick }) {
  return (
    <div className="example-tickets">
      <span className="chips-label">Example tickets</span>
      <p className="example-hint">Full sentences the model can interpret — not keywords.</p>
      <ul className="example-list">
        {examples.map((ex) => (
          <li key={ex.label}>
            <button
              type="button"
              className="example-card"
              disabled={disabled}
              onClick={() => onPick(ex.text)}
              title={ex.text}
            >
              <span className="example-label">{ex.label}</span>
              <span className="example-snippet">{ex.text}</span>
            </button>
          </li>
        ))}
      </ul>
    </div>
  );
}

function HitlToolBar({ label, toolName, onApprove, onReject, loading }) {
  return (
    <div className="hitl-bar">
      <p className="hitl-bar-title">Tool approval</p>
      <p className="bubble-text">
        <strong>{toolName}</strong> — {label}
      </p>
      <ApproveReject onApprove={onApprove} onReject={onReject} loading={loading} />
    </div>
  );
}

function ReplyEditBar({ value, onChange, onApprove, onReject, loading }) {
  return (
    <div className="hitl-bar">
      <p className="hitl-bar-title">Draft answer</p>
      <p className="meta-inline">Reject re-searches runbooks (max 4). Edit, then approve to send.</p>
      <textarea className="reply-edit" rows={5} value={value} onChange={(e) => onChange(e.target.value)} />
      <ApproveReject onApprove={onApprove} onReject={onReject} loading={loading} />
    </div>
  );
}

function ApproveReject({ onApprove, onReject, loading }) {
  return (
    <div className="hitl-actions">
      <button type="button" className="btn primary" disabled={loading} onClick={onApprove}>
        Approve
      </button>
      <button type="button" className="btn ghost reject" disabled={loading} onClick={onReject}>
        Reject
      </button>
    </div>
  );
}