import React, { useCallback, useEffect, useRef, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { ApiError, createNotice, deleteNotice, getNotices, updateNotice } from '../api/client';
import { Layout } from '../components/Layout';
import { Notice } from '../types/api';
import { formatCityDateTime } from '../utils/format';
import { useFocusTrap } from '../utils/useFocusTrap';

export function NoticesPage() {
  const navigate = useNavigate();

  const [notices, setNotices] = useState<Notice[] | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const [editingId, setEditingId] = useState<number | null>(null);
  const [title, setTitle] = useState('');
  const [body, setBody] = useState('');
  const [saving, setSaving] = useState(false);
  const [formError, setFormError] = useState<string | null>(null);
  const [deletingId, setDeletingId] = useState<number | null>(null);
  const [confirmDelete, setConfirmDelete] = useState<Notice | null>(null);
  const dialogRef = useRef<HTMLDivElement | null>(null);

  const closeDeleteDialog = useCallback(() => {
    if (deletingId === null) setConfirmDelete(null);
  }, [deletingId]);

  useFocusTrap(confirmDelete !== null, dialogRef, closeDeleteDialog);

  const fetchNotices = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const list = await getNotices();
      setNotices(list);
    } catch (err) {
      if (err instanceof ApiError) {
        if (err.status === 401 || err.code === 'NOT_SIGNED_IN') {
          navigate('/signin', { replace: true });
          return;
        }
        if (err.status === 403 && err.code === 'PENDING') {
          navigate('/waiting', { replace: true });
          return;
        }
        if (err.status === 403 && err.code === 'SUSPENDED') {
          navigate('/suspended', { replace: true });
          return;
        }
        setError(err.message);
      } else {
        setError('Could not load notices.');
      }
    } finally {
      setLoading(false);
    }
  }, [navigate]);

  useEffect(() => {
    void fetchNotices();
  }, [fetchNotices]);

  const startNew = () => {
    setEditingId(null);
    setTitle('');
    setBody('');
    setFormError(null);
  };

  const startEdit = (n: Notice) => {
    setEditingId(n.id);
    setTitle(n.title);
    setBody(n.body);
    setFormError(null);
  };

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!title.trim() || !body.trim()) {
      setFormError('Enter both a title and notice text.');
      return;
    }
    setSaving(true);
    setFormError(null);
    try {
      if (editingId !== null) {
        const updated = await updateNotice(editingId, { title: title.trim(), body: body.trim() });
        setNotices((prev) => (prev ? prev.map((n) => (n.id === editingId ? updated : n)) : [updated]));
      } else {
        const created = await createNotice({ title: title.trim(), body: body.trim() });
        setNotices((prev) => (prev ? [created, ...prev] : [created]));
      }
      startNew();
    } catch (err) {
      setFormError(err instanceof Error ? err.message : 'Could not save notice.');
    } finally {
      setSaving(false);
    }
  };

  const handleConfirmDelete = async () => {
    if (!confirmDelete) return;
    const id = confirmDelete.id;
    setDeletingId(id);
    setError(null);
    try {
      await deleteNotice(id);
      setNotices((prev) => (prev ? prev.filter((n) => n.id !== id) : prev));
      if (editingId === id) startNew();
      setConfirmDelete(null);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Could not delete notice.');
    } finally {
      setDeletingId(null);
    }
  };

  return (
    <Layout title="Notices">
      <div className="info-banner">
        <span>
          <strong>The AI uses this from its next answer.</strong> A notice can never allow a freeze.
        </span>
      </div>

      {error && (
        <div className="error-box" role="alert">
          <span>{error}</span>
          <button
            type="button"
            className="btn btn-secondary btn-small"
            onClick={() => void fetchNotices()}
          >
            Retry
          </button>
        </div>
      )}

      <div className="notices-grid">
        <section className="panel" aria-label="Saved notices">
          {loading && !notices ? (
            <div className="b2-skeleton-stack">
              {[1, 2].map((i) => (
                <div key={i} style={{ display: 'flex', flexDirection: 'column', gap: '8px' }}>
                  <div className="skeleton-line lg" style={{ width: '55%' }} />
                  <div className="skeleton-line" style={{ width: '92%' }} />
                  <div className="skeleton-line" style={{ width: '76%' }} />
                </div>
              ))}
            </div>
          ) : notices && notices.length === 0 ? (
            <div style={{ padding: 'var(--space-6)', color: 'var(--ink-2)', textAlign: 'center' }}>
              No bank notices saved yet. Add a notice on the right to guide customer replies.
            </div>
          ) : notices ? (
            <div className="notice-list">
              {notices.map((n) => (
                <article key={n.id} className="notice-item">
                  <div className="notice-item-head">
                    <h2 className="notice-title">{n.title}</h2>
                    <span className="countdown-muted num">
                      Updated {formatCityDateTime(n.updatedAt)}
                    </span>
                  </div>
                  <p className="notice-body">{n.body}</p>
                  <div className="notice-meta-row">
                    <div className="notice-actions">
                      <button
                        type="button"
                        className="btn btn-secondary btn-small"
                        onClick={() => startEdit(n)}
                      >
                        Edit
                      </button>
                      <button
                        type="button"
                        className="btn btn-secondary btn-small"
                        disabled={deletingId === n.id}
                        onClick={() => setConfirmDelete(n)}
                      >
                        {deletingId === n.id ? 'Removing…' : 'Delete'}
                      </button>
                    </div>
                  </div>
                </article>
              ))}
            </div>
          ) : null}
        </section>

        <section className="panel notice-editor" aria-label="Notice editor">
          <h2 className="section-heading">
            {editingId !== null ? 'Edit notice' : 'New notice'}
          </h2>
          <form
            style={{ display: 'flex', flexDirection: 'column', gap: 'var(--space-4)' }}
            onSubmit={(e) => void handleSubmit(e)}
            noValidate
          >
            {formError && (
              <div className="auth-error" role="alert">
                {formError}
              </div>
            )}

            <div className="field">
              <label htmlFor="notice-title" className="field-label">
                Title
              </label>
              <input
                id="notice-title"
                type="text"
                className="input"
                value={title}
                onChange={(e) => setTitle(e.target.value)}
                placeholder="e.g. Thursday branch desk hours"
              />
            </div>

            <div className="field">
              <label htmlFor="notice-body" className="field-label">
                Notice text
              </label>
              <textarea
                id="notice-body"
                className="textarea"
                rows={5}
                value={body}
                onChange={(e) => setBody(e.target.value)}
                placeholder="Plain guidance for customer replies (Bangla or English)…"
              />
            </div>

            <div className="notice-editor-actions">
              <button type="submit" className="btn btn-primary" disabled={saving}>
                {saving ? 'Saving…' : editingId !== null ? 'Save changes' : 'Add notice'}
              </button>
              {editingId !== null && (
                <button
                  type="button"
                  className="btn btn-secondary"
                  onClick={startNew}
                  disabled={saving}
                >
                  Cancel
                </button>
              )}
            </div>
          </form>
        </section>
      </div>

      {confirmDelete && (
        <div
          className="dialog-backdrop"
          role="dialog"
          aria-modal="true"
          aria-labelledby="delete-notice-title"
          onClick={(e) => {
            if (e.target === e.currentTarget && deletingId === null) setConfirmDelete(null);
          }}
        >
          <div ref={dialogRef} className="dialog-card">
            <h2 id="delete-notice-title" className="dialog-title">
              Delete “{confirmDelete.title}”?
            </h2>
            <p className="dialog-body">
              The AI will stop using this notice in future customer answers.
            </p>
            <div className="dialog-actions">
              <button
                type="button"
                className="btn btn-secondary"
                disabled={deletingId !== null}
                onClick={() => setConfirmDelete(null)}
              >
                Cancel
              </button>
              <button
                type="button"
                className="btn btn-danger"
                disabled={deletingId !== null}
                onClick={() => void handleConfirmDelete()}
              >
                {deletingId !== null ? 'Deleting…' : 'Delete notice'}
              </button>
            </div>
          </div>
        </div>
      )}
    </Layout>
  );
}
