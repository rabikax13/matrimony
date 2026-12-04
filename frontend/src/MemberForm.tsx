import { useEffect, useRef, useState } from 'react'
import type { FormEvent } from 'react'
import { AuthError, checkResponse, csrfHeaders, readProfileProgress } from './auth'
import ContactNumberForm from './ContactNumberForm'
import { ProfilePhotos } from './PhotoPages'
import { photoErrorMessage, uploadPhoto, writePhotoApi } from './photoApi'
import type { PhotoSelection } from './photoApi'
import './MemberForm.css'

type Field = {
  name: string
  label: string
  type?: 'date' | 'number' | 'gender' | 'textarea'
  placeholder?: string
  required?: boolean
  maxLength?: number
  min?: number
  max?: number
  step?: number
  wide?: boolean
}

const MIN_HEIGHT_CM = 50
const MAX_HEIGHT_CM = 275
const heightBounds = { type: 'number', min: MIN_HEIGHT_CM, max: MAX_HEIGHT_CM, step: 1 } as const
const heightRange = [MIN_HEIGHT_CM, MAX_HEIGHT_CM].join('–') + ' cm'

const profileFields: Field[] = [
  { name: 'fullName', label: 'Name', placeholder: 'Enter your full name', required: true, maxLength: 150 },
  { name: 'dateOfBirth', label: 'Date of birth', type: 'date', required: true },
  { name: 'gender', label: 'Gender', type: 'gender', required: true },
  { name: 'maritalStatus', label: 'Marital status', placeholder: 'Enter your marital status', required: true, maxLength: 50 },
  { name: 'heightCm', label: 'Height in cm', placeholder: 'e.g. 168', required: true, ...heightBounds },
  { name: 'education', label: 'Education', placeholder: 'Enter your highest qualification', required: true, maxLength: 150 },
  { name: 'occupation', label: 'Occupation', placeholder: 'Enter your occupation', required: true, maxLength: 150 },
  { name: 'city', label: 'City', placeholder: 'Enter your city', required: true, maxLength: 100 },
  { name: 'annualIncome', label: 'Annual income in INR (optional)', type: 'number', min: 0, max: 9999999999.99, step: 0.01 },
  { name: 'aboutMe', label: 'About me (optional)', type: 'textarea', placeholder: 'Introduce yourself', maxLength: 2000, wide: true },
]

const preferenceAges: Field[] = [
  { name: 'minAge', label: 'Minimum age', placeholder: 'From 25 years', type: 'number', min: 18, max: 2147483647 },
  { name: 'maxAge', label: 'Maximum age', placeholder: 'To 32 years', type: 'number', min: 18, max: 2147483647 },
]

const preferenceHeights: Field[] = [
  { name: 'minHeightCm', label: 'Minimum height in cm', placeholder: 'From 155 cm', ...heightBounds },
  { name: 'maxHeightCm', label: 'Maximum height in cm', placeholder: 'To 180 cm', ...heightBounds },
]

const preferenceDetails: Field[] = [
  { name: 'preferredCity', label: 'Preferred location', placeholder: 'Enter a city or region', maxLength: 100, wide: true },
  { name: 'preferredEducation', label: 'Education', placeholder: 'Enter preferred education', maxLength: 150 },
  { name: 'preferredMaritalStatus', label: 'Marital status', placeholder: 'Enter preferred marital status', maxLength: 50 },
  { name: 'preferredGender', label: 'Preferred gender', type: 'gender' },
]

const preferenceFields = [...preferenceAges, ...preferenceHeights, ...preferenceDetails]
type Values = Record<string, string>

const indiaDate = new Intl.DateTimeFormat('en-GB', {
  timeZone: 'Asia/Kolkata',
  year: 'numeric',
  month: 'numeric',
  day: 'numeric',
})

function ageError(values: Values): string | undefined {
  if (!values.dateOfBirth || !values.gender) return
  const [year, month, day] = values.dateOfBirth.split('-').map(Number)
  const parts = indiaDate.formatToParts()
  const todayYear = Number(parts.find(part => part.type === 'year')?.value)
  const todayMonth = Number(parts.find(part => part.type === 'month')?.value)
  const todayDay = Number(parts.find(part => part.type === 'day')?.value)
  const minimum = values.gender === 'FEMALE' ? 18 : 21
  const cutoffYear = todayYear - minimum
  const cutoffDay = Math.min(todayDay, new Date(Date.UTC(cutoffYear, todayMonth, 0)).getUTCDate())
  const birth = year * 10000 + month * 100 + day
  const cutoff = cutoffYear * 10000 + todayMonth * 100 + cutoffDay
  if (birth > cutoff) return 'You must be at least ' + minimum + ' years old.'
}

function heightError(value: string | undefined) {
  if (!value) return
  const centimeters = Number(value)
  if (!Number.isInteger(centimeters) || centimeters < MIN_HEIGHT_CM || centimeters > MAX_HEIGHT_CM) {
    return 'Enter a whole height between ' + MIN_HEIGHT_CM + ' and ' + MAX_HEIGHT_CM + ' cm.'
  }
}

function rangeError(minimum: string | undefined, maximum: string | undefined) {
  if (minimum && maximum && Number(maximum) < Number(minimum)) {
    return 'The maximum must be at least the minimum.'
  }
}

async function readRecord(path: string, signal: AbortSignal): Promise<Record<string, unknown> | null> {
  const response = await fetch(path, { signal })
  if (response.status === 401) {
    window.location.replace('/login')
    throw new Error('Your session expired.')
  }
  if (response.status === 404) return null
  await checkResponse(response)
  return response.json()
}

function MemberForm({ kind }: { kind: 'profile' | 'preferences' }) {
  const isProfile = kind === 'profile'
  const fields = isProfile ? profileFields : preferenceFields
  const endpoint = isProfile ? '/api/profiles/me' : '/api/preferences/me'
  const [values, setValues] = useState<Values>({})
  const [approvalStatus, setApprovalStatus] = useState<string | null>(null)
  const [reviewConfirmed, setReviewConfirmed] = useState(false)
  const [moderationReason, setModerationReason] = useState<string | null>(null)
  const [detailsChanged, setDetailsChanged] = useState(false)
  const [needsReview, setNeedsReview] = useState(false)
  const [loading, setLoading] = useState(true)
  const [loadFailed, setLoadFailed] = useState(false)
  const [saving, setSaving] = useState(false)
  const [saved, setSaved] = useState(false)
  const [message, setMessage] = useState('')
  const [photo, setPhoto] = useState<PhotoSelection>({ file: null })
  const [hasStoredPhoto, setHasStoredPhoto] = useState<boolean | null>(null)
  const [uploadedPhotoCount, setUploadedPhotoCount] = useState(0)
  const [errors, setErrors] = useState<Record<string, string[]>>({})
  const savedHeading = useRef<HTMLHeadingElement>(null)
  const photoPrompt = useRef<HTMLDialogElement>(null)
  const inReview = approvalStatus === 'PENDING' || approvalStatus === 'APPROVED'
  const readyToSave = inReview && hasStoredPhoto === true && !detailsChanged && !photo.file && !photo.error
  const clientErrors: Record<string, string | undefined> = isProfile
    ? { dateOfBirth: ageError(values), heightCm: heightError(values.heightCm) }
    : {
        maxAge: rangeError(values.minAge, values.maxAge),
        minHeightCm: heightError(values.minHeightCm),
        maxHeightCm: heightError(values.maxHeightCm) ?? rangeError(values.minHeightCm, values.maxHeightCm),
      }

  useEffect(() => {
    const controller = new AbortController()
    async function load() {
      try {
        if (!isProfile) {
          const profile = await readRecord('/api/profiles/me', controller.signal)
          if (controller.signal.aborted) return
          if (profile?.reviewConfirmed !== true) {
            setNeedsReview(true)
            return
          }
          setApprovalStatus(String(profile.approvalStatus))
          setModerationReason(typeof profile.moderationReason === 'string' ? profile.moderationReason : null)
        }
        const record = await readRecord(endpoint, controller.signal)
        if (controller.signal.aborted) return
        if (record) {
          setValues(Object.fromEntries(fields.map(({ name }) => [name, String(record[name] ?? '')])))
          if (isProfile) {
            setApprovalStatus(String(record.approvalStatus))
            setReviewConfirmed(record.reviewConfirmed === true)
            setModerationReason(typeof record.moderationReason === 'string' ? record.moderationReason : null)
          }
        }
      } catch (error) {
        if (controller.signal.aborted) return
        setMessage(error instanceof AuthError ? error.message : 'Could not load your information. Reload to try again.')
        setLoadFailed(true)
      } finally {
        if (!controller.signal.aborted) setLoading(false)
      }
    }
    void load()
    return () => controller.abort()
  }, [endpoint, fields, isProfile])

  useEffect(() => {
    if (saved) savedHeading.current?.focus()
  }, [saved])

  function checkPhoto() {
    if (photo.file) return true
    if (hasStoredPhoto === true) {
      if (!photo.error) return true
      document.getElementById('profile-photo-file')?.focus()
      return false
    }
    if (approvalStatus !== null && hasStoredPhoto === null) {
      setMessage('Check your saved photos in the Profile photo card, or choose a photo to continue.')
    } else {
      photoPrompt.current?.showModal()
    }
    return false
  }

  function openPhotoPicker() {
    photoPrompt.current?.close()
    const input = document.getElementById('profile-photo-file')
    input?.focus()
    input?.click()
  }

  function update(field: string, value: string) {
    setValues(previous => ({ ...previous, [field]: value }))
    if (isProfile) setDetailsChanged(true)
    setErrors(previous => ({
      ...previous,
      [field]: [],
      ...(field === 'gender' ? { dateOfBirth: [] } : {}),
      ...(field === 'minAge' ? { maxAge: [] } : {}),
      ...(field === 'minHeightCm' ? { maxHeightCm: [] } : {}),
    }))
  }

  async function saveDetails() {
    const headers = await csrfHeaders()
    headers.set('Content-Type', 'application/json')
    const payload = Object.fromEntries(fields.map(field => {
      const value = values[field.name]?.trim() || ''
      return [field.name, value === '' && !field.required ? null : field.type === 'number' ? Number(value) : value]
    }))
    const response = await fetch(endpoint, {
      method: isProfile && approvalStatus === null ? 'POST' : 'PUT',
      headers,
      body: JSON.stringify(payload),
    })
    await checkResponse(response)
  }

  async function submitForReview() {
    if (approvalStatus === null || detailsChanged || approvalStatus === 'APPROVED') {
      await saveDetails()
      setApprovalStatus('DRAFT')
      setReviewConfirmed(false)
      setDetailsChanged(false)
    }
    if (photo.file) {
      try {
        await uploadPhoto(photo.file)
        setPhoto({ file: null })
        setHasStoredPhoto(true)
        setUploadedPhotoCount(count => count + 1)
      } catch (failure) {
        if (failure instanceof AuthError && failure.status === 401) throw failure
        setPhoto({ file: photo.file, error: photoErrorMessage(failure) })
        setMessage('Your photo couldn’t be uploaded. Retry submitting for review to upload it.')
        document.getElementById('profile-photo')?.scrollIntoView({ block: 'nearest' })
        return
      }
    }
    await writePhotoApi('/api/profiles/me/submit', 'POST')
    setApprovalStatus('PENDING')
  }

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (saving || (isProfile && readyToSave)) return
    const invalid = fields.find(field => clientErrors[field.name])
    if (invalid) {
      document.getElementById(invalid.name)?.focus()
      return
    }
    if (isProfile && !checkPhoto()) return
    setSaving(true)
    setMessage('')
    setErrors({})
    try {
      if (isProfile) {
        await submitForReview()
      } else {
        await saveDetails()
        const latest = await readProfileProgress().catch(() => null)
        setApprovalStatus(latest?.approvalStatus ?? null)
        setModerationReason(latest?.moderationReason ?? null)
        setSaved(true)
      }
    } catch (error) {
      if (error instanceof AuthError && error.status === 401) {
        window.location.replace('/login')
        return
      }
      const fieldErrors = error instanceof AuthError ? error.body.fieldErrors ?? {} : {}
      setErrors(fieldErrors)
      setMessage(error instanceof AuthError ? error.message : 'Could not save your information. Try again.')
      const firstFieldError = fields.find(field => fieldErrors[field.name]?.length)
      if (firstFieldError) document.getElementById(firstFieldError.name)?.focus()
    } finally {
      setSaving(false)
    }
  }

  async function confirmProfile() {
    if (saving || !checkPhoto()) return
    if (!readyToSave) {
      setMessage('Select Submit profile for review first. Then select Save profile.')
      document.getElementById('submit-profile-review')?.focus()
      return
    }
    setSaving(true)
    setMessage('')
    try {
      await writePhotoApi('/api/profiles/me/confirm-review', 'POST')
      setReviewConfirmed(true)
      setSaved(true)
    } catch (error) {
      if (error instanceof AuthError) {
        if (error.status === 401) {
          window.location.replace('/login')
          return
        }
        if (error.body.code === 'PROFILE_REVIEW_REQUIRED') {
          setApprovalStatus('DRAFT')
        }
        if (error.body.code === 'PROFILE_PHOTO_REQUIRED') {
          setHasStoredPhoto(false)
          photoPrompt.current?.showModal()
          return
        }
      }
      setMessage(error instanceof AuthError ? error.message : 'Could not save your information. Try again.')
    } finally {
      setSaving(false)
    }
  }

  function renderField(field: Field) {
    const fieldError = clientErrors[field.name] ?? errors[field.name]?.[0]
    const hint = field.name === 'dateOfBirth' ? 'Minimum age is 18 for women and 21 for men.'
      : field.name === 'heightCm' ? heightRange : undefined
    const props = {
      id: field.name,
      value: values[field.name] ?? '',
      onChange: (event: React.ChangeEvent<HTMLInputElement | HTMLSelectElement | HTMLTextAreaElement>) =>
        update(field.name, event.target.value),
      required: field.required,
      'aria-invalid': Boolean(fieldError),
      'aria-describedby': fieldError ? field.name + '-error' : hint ? field.name + '-hint' : undefined,
    }
    return (
      <div className={field.wide ? 'full-field' : undefined} key={field.name}>
        <label htmlFor={field.name}>{field.label}</label>
        {field.type === 'gender' ? (
          <select {...props}>
            <option value="">{field.required ? 'Select gender' : 'No preference'}</option>
            <option value="FEMALE">Woman</option>
            <option value="MALE">Man</option>
          </select>
        ) : field.type === 'textarea' ? (
          <textarea {...props} maxLength={field.maxLength} rows={4} placeholder={field.placeholder} />
        ) : (
          <input {...props} type={field.type ?? 'text'} maxLength={field.maxLength}
            min={field.min} max={field.max} step={field.step} placeholder={field.placeholder} />
        )}
        {fieldError && <p className="error" id={field.name + '-error'}>{fieldError}</p>}
        {hint && !fieldError && <p className="field-hint" id={field.name + '-hint'}>{hint}</p>}
      </div>
    )
  }

  if (saved) {
    return (
      <div className="member-success">
        <h1 id="page-title" ref={savedHeading} tabIndex={-1}>{isProfile ? 'Profile saved' : 'Preferences saved'}</h1>
        {isProfile ? <a className="primary-link" href="/preferences">Set partner preferences</a>
          : approvalStatus === 'APPROVED' ? <>
            <p>Your profile is live. A newly uploaded photo stays private until it passes review.</p>
            <a className="primary-link" href="/search">Search profiles</a>
            <a href="/interests">View interests</a>
          </> : <>
            <p>{approvalStatus === 'REJECTED'
              ? 'Review your profile and resubmit it before using Search and Interests.'
              : moderationReason === 'PHOTO_REQUIRED'
                ? 'Upload a different photo to publish your profile.'
                : moderationReason
                  ? 'A moderator needs to check your submission before it appears in search.'
                  : 'Open your account for the latest profile status.'}</p>
            <a className="primary-link" href={moderationReason === 'PHOTO_REQUIRED' ? '/profile' : '/account'}>
              {moderationReason === 'PHOTO_REQUIRED' ? 'Add a photo' : 'View profile status'}
            </a>
          </>}
      </div>
    )
  }

  return (
    <>
      <div className="onboarding-heading">
        <div>
          <h1 id="page-title">{isProfile ? 'Tell us about yourself' : 'Who are you looking for?'}</h1>
          <p>{isProfile ? 'A few details help us find more meaningful matches for you.'
            : 'Share what matters to you. You can change these preferences later.'}</p>
        </div>
        <nav className="onboarding-steps" aria-label="Profile setup">
          <a href="/profile" aria-current={isProfile ? 'step' : undefined}>1 Profile details</a>
          <span aria-hidden="true">—</span>
          {isProfile && !reviewConfirmed ? <span>2 Partner preferences</span>
            : <a href="/preferences" aria-current={isProfile ? undefined : 'step'}>2 Partner preferences</a>}
        </nav>
      </div>
      {loading && <p role="status">Loading…</p>}
      {!loading && isProfile && moderationReason === 'PHOTO_REQUIRED' && hasStoredPhoto !== true &&
        <p role="status">Your profile needs a new photo before it can appear in search.</p>}
      {!loading && isProfile && (moderationReason === 'DUPLICATE_PROFILE' || moderationReason === 'DUPLICATE_PHOTO') &&
        <p role="status">A moderator needs to check your submission before it appears in search.</p>}
      {needsReview && <p><a href="/profile">Submit your profile for review</a> and select Save profile before setting preferences.</p>}
      {loadFailed && <p className="error" role="alert">{message}</p>}
      {!loading && !loadFailed && !needsReview && (
        <div className="onboarding-grid">
          <form className="member-panel" onSubmit={(event) => void submit(event)} aria-busy={saving}>
            <h2>{isProfile ? 'Personal details' : 'Your partner preferences'}</h2>
            <fieldset className="member-form-fields" disabled={saving}>
              {isProfile ? (
                <div className="member-fields">{fields.map(renderField)}</div>
              ) : (
                <div className="member-fields">
                  <fieldset className="preference-range">
                    <legend>Preferred age range</legend>
                    <div className="member-fields">{preferenceAges.map(renderField)}</div>
                  </fieldset>
                  <fieldset className="preference-range">
                    <legend>Preferred height range</legend>
                    <div className="member-fields">{preferenceHeights.map(renderField)}</div>
                    <p className="field-hint">Allowed heights {heightRange}</p>
                  </fieldset>
                  {preferenceDetails.map(renderField)}
                </div>
              )}
            </fieldset>
            {message && <p className="error" role="alert">{message}</p>}
            {isProfile && !readyToSave && !message &&
              <p className="field-hint">Choose or reuse a photo, then submit for review before saving your profile.</p>}
            {isProfile && readyToSave && <p className="profile-review-status" role="status">
              {approvalStatus === 'APPROVED' ? 'Profile approved.' : 'Profile submitted for review.'}
            </p>}
            <div className="member-actions">
              {isProfile ? <>
                <button id="submit-profile-review" type="submit" className={readyToSave ? 'secondary-button' : undefined}
                  disabled={saving || readyToSave}>Submit profile for review</button>
                <button type="button" className={readyToSave ? undefined : 'secondary-button'}
                  disabled={saving} onClick={() => void confirmProfile()}>Save profile</button>
              </> : <>
                <a href="/profile" className="primary-link secondary-button">Back</a>
                <button disabled={saving}>{saving ? 'Saving…' : 'Save preferences'}</button>
              </>}
            </div>
          </form>
          <aside className="onboarding-aside" aria-label={isProfile ? 'Photo and contact details' : 'About partner preferences'}>
            {isProfile ? (
              <>
                <ProfilePhotos profileExists={approvalStatus !== null} locked={saving} photo={photo} setPhoto={setPhoto}
                  uploadCount={uploadedPhotoCount} onStoredPhotoChange={setHasStoredPhoto} />
                <ContactNumberForm />
              </>
            ) : (
              <section className="member-panel preferences-note">
                <h2>A little flexibility goes a long way</h2>
                <p>Leave a field blank for no preference. The preferences you save help calculate match scores.</p>
              </section>
            )}
          </aside>
        </div>
      )}
      {isProfile && <dialog className="photo-requirement" ref={photoPrompt}
        aria-labelledby="photo-requirement-heading" aria-describedby="photo-requirement-detail">
        <h2 id="photo-requirement-heading">Upload a profile photo first</h2>
        <p id="photo-requirement-detail">Choose a JPEG or PNG, then submit your profile for review. After it’s submitted, select Save profile.</p>
        <div className="member-actions">
          <button type="button" className="secondary-button" onClick={() => photoPrompt.current?.close()}>Back</button>
          <button type="button" onClick={openPhotoPicker}>Choose a photo</button>
        </div>
      </dialog>}
    </>
  )
}

export default MemberForm
