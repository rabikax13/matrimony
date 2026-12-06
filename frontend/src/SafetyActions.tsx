import { useEffect, useId, useRef, useState } from 'react'
import type { FormEvent } from 'react'
import { AuthError, checkResponse, csrfHeaders } from './auth'
import './SafetyPages.css'

import { reportReasons } from './reportReasons'

interface Props {
  profileId: string
  name: string
  returnTo: '/search' | '/chats'
  inCall?: boolean
}

export default function SafetyActions({ profileId, name, returnTo, inCall = false }: Props) {
  const [action, setAction] = useState<'block' | 'report' | null>(null)
  const [busy, setBusy] = useState(false)
  const [issue, setIssue] = useState('')
  const [reported, setReported] = useState(false)
  const dialog = useRef<HTMLDialogElement>(null)
  const opener = useRef<HTMLButtonElement | null>(null)
  const titleId = useId()
  const descriptionId = useId()

  useEffect(() => {
    if (action && !dialog.current?.open) dialog.current?.showModal()
  }, [action])

  function close() {
    dialog.current?.close()
    opener.current?.focus()
    setAction(null)
    setIssue('')
  }

  async function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (!action || busy) return
    const fields = new FormData(event.currentTarget)
    const blocking = action === 'block'
    setIssue('')
    setBusy(true)
    try {
      const headers = await csrfHeaders()
      headers.set('Content-Type', 'application/json')
      const response = await fetch(blocking ? '/api/blocks' : '/api/reports', {
        method: 'POST',
        headers,
        body: JSON.stringify(blocking
          ? { profileId }
          : { profileId, reason: fields.get('reason'), description: fields.get('description') }),
      })
      await checkResponse(response)
      if (blocking) {
        window.location.replace(returnTo)
        return
      }
      close()
      setReported(true)
    } catch (error) {
      setIssue(error instanceof AuthError
        ? error.body.fieldErrors?.description?.[0] ?? error.message
        : 'Could not connect. Try again.')
    } finally {
      setBusy(false)
    }
  }

  return <section className="safety-actions" aria-label={inCall ? 'Call safety' : 'Profile safety'}>
    <div className="safety-buttons">
      <button type="button" className="secondary-button" onClick={event => {
        opener.current = event.currentTarget
        setAction('report')
      }}>{inCall ? 'Report during call' : 'Report profile'}</button>
      <button type="button" className="secondary-button safety-danger" onClick={event => {
        opener.current = event.currentTarget
        setAction('block')
      }}>{inCall ? 'Block during call' : 'Block profile'}</button>
    </div>
    {reported && <p role="status">Report sent for admin review.</p>}
    {action && <dialog className="safety-dialog" ref={dialog} aria-labelledby={titleId} aria-describedby={descriptionId}
      onCancel={event => { event.preventDefault(); if (!busy) close() }}>
      <form onSubmit={save}>
        <h2 id={titleId}>{action === 'block' ? 'Block ' : 'Report '}{name}?</h2>
        <p id={descriptionId}>{action === 'block'
          ? 'You’ll disappear from each other’s search results, interests, and chats. Any open call and chat between you will close.'
          : 'Your report goes to the moderation team.'}</p>
        {action === 'report' && <fieldset disabled={busy}>
          <label>Reason
            <select name="reason" defaultValue="" required>
              <option value="" disabled>Select a reason</option>
              {Object.entries(reportReasons).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
            </select>
          </label>
          <label>Details (optional)
            <textarea name="description" maxLength={1000} rows={4} />
          </label>
        </fieldset>}
        {issue && <p className="error" role="alert">{issue}</p>}
        <div className="safety-buttons">
          <button type="button" className="secondary-button" disabled={busy} onClick={close}>Cancel</button>
          <button type="submit" disabled={busy}>{action === 'block'
            ? busy ? 'Blocking…' : 'Confirm block'
            : busy ? 'Sending…' : 'Send report'}</button>
        </div>
      </form>
    </dialog>}
  </section>
}
