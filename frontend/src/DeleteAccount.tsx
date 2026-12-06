import { useRef, useState } from 'react'
import type { FormEvent } from 'react'
import { AuthError, checkResponse, csrfHeaders } from './auth'
import './LegalPages.css'

export default function DeleteAccount() {
  const dialog = useRef<HTMLDialogElement>(null)
  const trigger = useRef<HTMLButtonElement>(null)
  const [confirmation, setConfirmation] = useState('')
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)

  function close() {
    dialog.current?.close()
    trigger.current?.focus()
    setConfirmation('')
    setError('')
  }

  async function erase(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (confirmation !== 'DELETE' || busy) return
    setBusy(true)
    setError('')
    try {
      const headers = await csrfHeaders()
      headers.set('Content-Type', 'application/json')
      const response = await fetch('/api/account/me', { method: 'DELETE', headers, body: JSON.stringify({ confirmation }) })
      await checkResponse(response)
      window.location.replace('/login?account=deleted')
    } catch (failure) {
      setError(failure instanceof AuthError
        ? failure.status === 401 ? 'Your session ended. Sign in again to check your account.'
          : failure.body.fieldErrors?.confirmation?.[0] ?? failure.message
        : 'Could not connect. Try again.')
      setBusy(false)
    }
  }

  return <section className="account-erasure" aria-labelledby="account-erasure-title">
    <h2 id="account-erasure-title">Delete your account</h2>
    <p>Permanently remove your profile, photos, preferences, interests, and chats.</p>
    <button type="button" className="erase-outline" ref={trigger}
      onClick={() => dialog.current?.showModal()}>Delete account</button>
    <dialog ref={dialog} className="erase-dialog" aria-labelledby="erase-title" aria-describedby="erase-description"
      onCancel={event => { event.preventDefault(); if (!busy) close() }}>
      <form onSubmit={erase} aria-busy={busy}>
        <h2 id="erase-title">Permanently delete your account?</h2>
        <p id="erase-description">You’ll be signed out and your profile and conversations will disappear.
          Photo and hosted verification cleanup can take longer. This action can’t be undone.</p>
        <label htmlFor="erase-confirmation">Type DELETE to confirm</label>
        <input id="erase-confirmation" type="text" value={confirmation} readOnly={busy} required
          autoComplete="off" autoCapitalize="off" spellCheck={false}
          onChange={event => { setConfirmation(event.target.value); setError('') }} />
        {error && <p className="error" role="alert">{error}</p>}
        <div className="erase-actions">
          <button type="button" className="secondary-button" disabled={busy} onClick={close}>Cancel</button>
          <button type="submit" className="erase-submit" disabled={busy || confirmation !== 'DELETE'}>
            {busy ? 'Deleting…' : 'Permanently delete'}</button>
        </div>
      </form>
    </dialog>
  </section>
}
