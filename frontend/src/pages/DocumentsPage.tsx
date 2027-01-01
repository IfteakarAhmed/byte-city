import { useCallback, useEffect, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { ApiError, getDocumentDetail, getDocuments } from '../api/client';
import { Layout } from '../components/Layout';
import { MarkdownView } from '../components/MarkdownView';
import { DocumentDetail, DocumentItem } from '../types/api';
import { documentKindLabel, documentStateLabel } from '../utils/format';

function stripMatchingFirstH1(text: string, title: string): string {
  const lines = text.replace(/\r\n/g, '\n').split('\n');
  const firstNonEmpty = lines.findIndex((l) => l.trim().length > 0);
  if (firstNonEmpty === -1) return text;
  const match = /^#\s+(.+)$/.exec(lines[firstNonEmpty].trim());
  if (match && match[1].trim().toLowerCase() === title.trim().toLowerCase()) {
    lines.splice(firstNonEmpty, 1);
    return lines.join('\n').trimStart();
  }
  return text;
}

export function DocumentsPage() {
  const { id } = useParams<{ id: string }>();
  const navigate = useNavigate();

  const [docs, setDocs] = useState<DocumentItem[] | null>(null);
  const [detail, setDetail] = useState<DocumentDetail | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const loadList = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const res = await getDocuments();
      setDocs(res);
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
        setError('Could not load documents.');
      }
    } finally {
      setLoading(false);
    }
  }, [navigate]);

  const loadDetail = useCallback(
    async (docId: string) => {
      setLoading(true);
      setError(null);
      try {
        const res = await getDocumentDetail(docId);
        setDetail(res);
      } catch (err) {
        if (err instanceof ApiError) {
          if (err.status === 401 || err.code === 'NOT_SIGNED_IN') {
            navigate('/signin', { replace: true });
            return;
          }
          if (err.status === 403 || err.status === 404) {
            setError('This document was not found or is not available to your bank.');
          } else {
            setError(err.message);
          }
        } else {
          setError('Could not load document.');
        }
      } finally {
        setLoading(false);
      }
    },
    [navigate]
  );

  useEffect(() => {
    if (id) {
      setDetail(null);
      void loadDetail(id);
    } else {
      setDetail(null);
      void loadList();
    }
  }, [id, loadList, loadDetail]);

  if (id) {
    return (
      <Layout title={detail ? detail.id : id}>
        <div className="case-crumb">
          <Link to="/documents" className="case-back-link">
            ← Back to documents
          </Link>
          <span className="tag tag-neutral">Read only</span>
        </div>

        {error && (
          <div className="error-box" role="alert">
            <span>{error}</span>
            <button
              type="button"
              className="btn btn-secondary btn-small"
              onClick={() => void loadDetail(id)}
            >
              Retry
            </button>
          </div>
        )}

        {loading && !detail ? (
          <div className="panel doc-reader-panel" aria-label="Loading document">
            <div className="skeleton-line lg" style={{ width: '60%' }} />
            <div className="skeleton-line" style={{ width: '90%' }} />
            <div className="skeleton-line" style={{ width: '82%' }} />
            <div className="skeleton-line" style={{ width: '74%' }} />
          </div>
        ) : detail ? (
          <article className="panel doc-reader-panel">
            <header className="doc-reader-header">
              <div className="doc-reader-meta">
                <span className="mono">{detail.id}</span>
                <span>{documentKindLabel(detail.kind)}</span>
                <span className="tag tag-neutral">{documentStateLabel(detail.state)}</span>
                {detail.usedForFreezes && (
                  <span className="tag tag-neutral">Used for freezes</span>
                )}
              </div>
              <h2 style={{ fontSize: '20px', fontWeight: 600, lineHeight: 1.35 }}>
                {detail.title}
              </h2>
              <div className="doc-reader-meta num">
                <span>Issued {detail.issued}</span>
                <span>· Effective {detail.effective}</span>
                <span>· Read-only bank and City Banking Office document</span>
              </div>
            </header>

            <MarkdownView text={stripMatchingFirstH1(detail.text, detail.title)} />
          </article>
        ) : null}
      </Layout>
    );
  }

  return (
    <Layout title="Documents">
      <div className="info-banner">
        <span>
          <strong>Read only.</strong> Your bank’s manuals, circulars, and City Banking Office
          notices. Rules are updated only by official issuers.
        </span>
        <span className="tag tag-neutral">Read only</span>
      </div>

      {error && (
        <div className="error-box" role="alert">
          <span>{error}</span>
          <button
            type="button"
            className="btn btn-secondary btn-small"
            onClick={() => void loadList()}
          >
            Retry
          </button>
        </div>
      )}

      {loading && !docs ? (
        <div className="panel b2-skeleton-stack" aria-label="Loading documents">
          {[1, 2, 3, 4].map((i) => (
            <div key={i} className="b2-skeleton-row">
              <div className="skeleton-line" />
              <div className="skeleton-line" />
              <div className="skeleton-line" />
              <div className="skeleton-line" />
            </div>
          ))}
        </div>
      ) : docs && docs.length === 0 ? (
        <div className="empty-box">
          <p>No documents are available for your bank yet.</p>
        </div>
      ) : docs ? (
        <div className="panel">
          <div className="data-table-wrap">
            <table className="data-table">
              <thead>
                <tr>
                  <th scope="col">ID</th>
                  <th scope="col">Title</th>
                  <th scope="col">Kind</th>
                  <th scope="col">State</th>
                  <th scope="col">Freeze rule</th>
                  <th scope="col" className="col-num">
                    Effective
                  </th>
                </tr>
              </thead>
              <tbody>
                {docs.map((doc) => {
                  const href = `/documents/${encodeURIComponent(doc.id)}`;
                  return (
                    <tr
                      key={doc.id}
                      className="data-table-row-link"
                      onClick={(e) => {
                        const t = e.target as HTMLElement;
                        if (t.closest('a, button')) return;
                        navigate(href);
                      }}
                    >
                      <td>
                        <Link to={href} className="mono" style={{ fontWeight: 500 }}>
                          {doc.id}
                        </Link>
                      </td>
                      <td style={{ fontWeight: 500 }}>{doc.title}</td>
                      <td>{documentKindLabel(doc.kind)}</td>
                      <td>
                        <span className="tag tag-neutral">{documentStateLabel(doc.state)}</span>
                      </td>
                      <td>
                        {doc.usedForFreezes ? (
                          <span className="tag tag-neutral">Used for freezes</span>
                        ) : (
                          <span className="countdown-muted">No</span>
                        )}
                      </td>
                      <td className="col-num num countdown-muted">{doc.effective}</td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>

          <div className="data-mobile-list">
            {docs.map((doc) => (
              <Link
                key={doc.id}
                to={`/documents/${encodeURIComponent(doc.id)}`}
                className="data-mobile-item"
                style={{ color: 'inherit', textDecoration: 'none' }}
              >
                <div className="data-mobile-row">
                  <span className="mono" style={{ color: 'var(--action)', fontWeight: 500 }}>
                    {doc.id}
                  </span>
                  <span className="tag tag-neutral">{documentStateLabel(doc.state)}</span>
                </div>
                <div style={{ fontWeight: 500 }}>{doc.title}</div>
                <div className="data-mobile-row countdown-muted num">
                  <span>
                    {documentKindLabel(doc.kind)}
                    {doc.usedForFreezes ? ' · Used for freezes' : ''}
                  </span>
                  <span>Effective {doc.effective}</span>
                </div>
              </Link>
            ))}
          </div>
        </div>
      ) : null}
    </Layout>
  );
}
