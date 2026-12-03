import { useEffect, useState } from 'react'
import { AuthError, checkResponse, csrfHeaders } from './auth'
import { reportReasons } from './reportReasons'
import './SafetyPages.css'

type Status = 'OPEN' | 'REVIEWED'

interface Report {
  id: string
  reporterName: string
  reportedName: string
  reason: keyof typeof reportReasons
  description: string | null
  createdAt: string
  reviewedAt: string | null
}

const date = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium', timeStyle: 'short' })

export default function AdminReportsPage() {
  const status: Status = new URLSearchParams(window.location.search).get('status') === 'reviewed' ? 'REVIEWED' : 'OPEN'
  const [reports, setReports] = useState<Report[] | null>(null)
  const [loadError, setLoadError] = useState('')
  const [actionError, setActionError] = useState('')
  const [notice, setNotice] = useState('')
  const [busy, setBusy] = useState<string | null>(null)
  const [reload, setReload] = useState(0)

  useEffect(() => {
    const controller = new AbortController()
    async function load() {
      try {
        const response = await fetch('/api/admin/reports?status=' + status, { signal: controller.signal })
        await checkResponse(response)
        const rows: Report[] = await response.json()
        if (!controller.signal.aborted) setReports(rows)
      } catch (error) {
        if (!controller.signal.aborted) setLoadError(error instanceof AuthError ? error.message : 'Could not load reports.')
      }
    }
    void load()
    return () => controller.abort()
  }, [status, reload])

  async function review(id: string) {
    setBusy(id)
    setActionError('')
    setNotice('')
    try {
      const response = await fetch('/api/admin/reports/' + id, { method: 'PATCH', headers: await csrfHeaders() })
      await checkResponse(response)
      setReports(current => current?.filter(report => report.id !== id) ?? [])
      setNotice('Report marked as reviewed.')
    } catch (error) {
      setActionError(error instanceof AuthError ? error.message : 'Could not update the report. Try again.')
    } finally {
      setBusy(null)
    }
  }

  return <>
    <h1 id="page-title">Member reports</h1>
    <nav className="report-tabs" aria-label="Report status">
      <a href="/admin/reports" aria-current={status === 'OPEN' ? 'page' : undefined}>Open</a>
      <a href="/admin/reports?status=reviewed" aria-current={status === 'REVIEWED' ? 'page' : undefined}>Reviewed</a>
    </nav>
    {notice && <p role="status">{notice}</p>}
    {actionError && <p role="alert" className="error">{actionError}</p>}
    {loadError ? <div className="discovery-state">
      <p role="alert" className="error">{loadError}</p>
      <button className="secondary-button" type="button"
        onClick={() => { setLoadError(''); setReload(value => value + 1) }}>Try again</button>
    </div> : !reports ? <p className="discovery-state" role="status">Loading member reports…</p>
      : reports.length === 0 ? <p className="discovery-state">{status === 'OPEN' ? 'No open reports.' : 'No reviewed reports.'}</p>
        : <ul className="report-list">
          {reports.map(report => <li className="discovery-panel report-card" key={report.id}>
            <h2>{report.reportedName}</h2>
            <dl>
              <div><dt>Reported by</dt><dd>{report.reporterName}</dd></div>
              <div><dt>Reason</dt><dd>{reportReasons[report.reason]}</dd></div>
              <div><dt>Received</dt><dd><time dateTime={report.createdAt}>{date.format(new Date(report.createdAt))}</time></dd></div>
              {report.reviewedAt && <div><dt>Reviewed</dt><dd>
                <time dateTime={report.reviewedAt}>{date.format(new Date(report.reviewedAt))}</time>
              </dd></div>}
            </dl>
            {report.description && <p className="report-description">{report.description}</p>}
            {status === 'OPEN' && <button type="button" disabled={busy !== null} onClick={() => void review(report.id)}>
              {busy === report.id ? 'Saving…' : 'Mark reviewed'}
            </button>}
          </li>)}
        </ul>}
  </>
}
