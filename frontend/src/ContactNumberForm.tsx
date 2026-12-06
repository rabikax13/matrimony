import { useEffect, useState } from 'react'
import type { FormEvent } from 'react'
import { AuthError, checkResponse, csrfHeaders } from './auth'

const contactPath = '/api/account/me/contact-number'

function ContactNumberForm() {
  const [number, setNumber] = useState('')
  const [added, setAdded] = useState(false)
  const [checking, setChecking] = useState(true)
  const [saving, setSaving] = useState(false)
  const [saved, setSaved] = useState(false)
  const [error, setError] = useState('')

  useEffect(() => {
    const controller = new AbortController()
    async function load() {
      try {
        const response = await fetch(contactPath, { signal: controller.signal })
        await checkResponse(response)
        const result: { hasContactNumber: boolean } = await response.json()
        if (!controller.signal.aborted) setAdded(result.hasContactNumber)
      } catch {
        if (!controller.signal.aborted) setError('Could not check your saved contact number.')
      } finally {
        if (!controller.signal.aborted) setChecking(false)
      }
    }
    void load()
    return () => controller.abort()
  }, [])

  async function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setSaving(true)
    setSaved(false)
    setError('')
    try {
      const headers = await csrfHeaders()
      headers.set('Content-Type', 'application/json')
      const response = await fetch(contactPath, {
        method: 'PUT',
        headers,
        body: JSON.stringify({ contactNumber: number.trim() }),
      })
      await checkResponse(response)
      setAdded(true)
      setNumber('')
      setSaved(true)
    } catch (failure) {
      if (failure instanceof AuthError && failure.status === 401) {
        window.location.replace('/login')
        return
      }
      setError(failure instanceof AuthError
        ? failure.body.fieldErrors?.contactNumber?.[0] ?? failure.message
        : 'Could not save your contact number. Try again.')
    } finally {
      setSaving(false)
    }
  }

  return (
    <section className="member-panel" aria-labelledby="contact-title">
      <h2 id="contact-title">Private contact number</h2>
      <form onSubmit={(event) => void save(event)} aria-busy={saving}>
        <label htmlFor="contactNumber">Contact number (optional)</label>
        <input id="contactNumber" type="tel" autoComplete="tel" maxLength={40} required
          readOnly={saving} value={number} placeholder="+91"
          onChange={(event) => { setNumber(event.target.value); setError(''); setSaved(false) }}
          aria-invalid={Boolean(error)} aria-describedby={error ? 'contact-hint contact-error' : 'contact-hint'} />
        <p className="field-hint" id="contact-hint">Stored privately in your account. Phone sharing uses the separate number you verify under Account.</p>
        {error && <p id="contact-error" className="error" role="alert">{error}</p>}
        <button className="secondary-button" disabled={checking || saving || !number.trim()}>
          {saving ? 'Saving…' : added ? 'Update contact number' : 'Save contact number'}
        </button>
        {added && <p className="field-hint" role="status">{saved ? 'Contact number saved privately.' : 'A contact number is saved.'}</p>}
      </form>
    </section>
  )
}

export default ContactNumberForm
