import { useEffect, useRef, useState } from 'react'
import { photoErrorMessage, readPhotoApi, writePhotoApi } from './photoApi'
import type { PhotoSelection } from './photoApi'
import './PhotoPages.css'

interface Preview {
  photo: { id: string; approvalStatus: string }
  previewUrl: string
}

function canReusePhoto({ photo }: Preview) {
  return photo.approvalStatus === 'PENDING' || photo.approvalStatus === 'APPROVED'
}

interface PhotoReview {
  id: string
  profileId: string
  fullName: string
  previewUrl: string
}

interface ProfileReview {
  id: string
  fullName: string
  gender: string
  dateOfBirth: string
  maritalStatus: string
  city: string
  education: string
  occupation: string
  aboutMe: string | null
  hasApprovedPhoto: boolean
  preferencesReady: boolean
}

interface AuditEntry {
  id: number
  adminAccountId: string | null
  action: string
  targetId: string | null
  reason: string | null
  createdAt: string
}

function PreviewImage({ url, alt }: { url: string; alt: string }) {
  const [failedUrl, setFailedUrl] = useState('')
  return failedUrl === url ? <p>Preview unavailable. Refresh previews to try again.</p>
    : <img src={url} alt={alt} loading="lazy" onError={() => setFailedUrl(url)} />
}

interface ProfilePhotosProps {
  profileExists: boolean
  locked: boolean
  photo: PhotoSelection
  setPhoto: (photo: PhotoSelection) => void
  uploadCount: number
  onStoredPhotoChange: (available: boolean) => void
}

export function ProfilePhotos({ profileExists, locked, photo, setPhoto, uploadCount, onStoredPhotoChange }: ProfilePhotosProps) {
  const [photos, setPhotos] = useState<Preview[]>([])
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')
  const [refreshCount, setRefreshCount] = useState(0)
  const section = useRef<HTMLElement>(null)

  useEffect(() => {
    if (window.location.hash === '#profile-photo') section.current?.scrollIntoView()
  }, [])

  useEffect(() => {
    if (!profileExists) return
    const controller = new AbortController()
    void readPhotoApi<Preview[]>('/api/photos', controller.signal).then(results => {
      if (controller.signal.aborted) return
      setPhotos(results)
      onStoredPhotoChange(results.some(canReusePhoto))
      setError('')
    }).catch(failure => {
      if (!controller.signal.aborted) setError(photoErrorMessage(failure))
    }).finally(() => {
      if (!controller.signal.aborted) setLoading(false)
    })
    return () => controller.abort()
  }, [profileExists, uploadCount, refreshCount, onStoredPhotoChange])

  function selectFile(event: React.ChangeEvent<HTMLInputElement>) {
    const nextFile = event.currentTarget.files?.[0] ?? null
    if (!nextFile) {
      setPhoto({ file: null })
      return
    }
    const isImage = nextFile.type
      ? ['image/jpeg', 'image/png'].includes(nextFile.type)
      : /\.(jpe?g|png)$/i.test(nextFile.name)
    const error = !isImage || !nextFile.size ? 'Choose a JPEG or PNG image.'
      : nextFile.size > 5 * 1024 * 1024 ? 'Use an image no larger than 5 MiB.' : undefined
    if (error) event.currentTarget.value = ''
    setPhoto(error ? { file: null, error } : { file: nextFile })
  }

  return (
    <section className="member-panel profile-photo-card" id="profile-photo" ref={section} aria-labelledby="profile-photo-title">
      <h2 id="profile-photo-title">Profile photo</h2>
      {!photos.length && <div className="profile-photo-panel">
        <p>{profileExists && loading ? 'Loading photos…' : 'Your photo goes here'}</p>
      </div>}
      <div className="profile-photo-chooser">
        <label htmlFor="profile-photo-file">Choose photo</label>
        <input id="profile-photo-file" key={uploadCount} type="file" accept=".jpg,.jpeg,.png,image/jpeg,image/png"
          disabled={locked} onChange={selectFile} aria-invalid={Boolean(photo.error)}
          aria-describedby={photo.error ? 'profile-photo-hint profile-photo-error' : 'profile-photo-hint'} />
        <p className="field-hint" id="profile-photo-hint">JPEG or PNG · Up to 5 MiB. Photos stay private during review.</p>
        {photo.file && <p className="field-hint">Your selected photo uploads when you submit for review.</p>}
        {!photo.file && !photo.error && !error && (!profileExists || !loading) &&
          <p className="field-hint">{photos.some(canReusePhoto)
            ? 'You can reuse your uploaded photo or choose a new one.'
            : 'Add a photo before submitting your profile for review.'}</p>}
      </div>
      {photos.length > 0 && <ul className="photo-grid">
        {photos.map(({ photo, previewUrl }) => <li key={photo.id}>
          <PreviewImage url={previewUrl} alt="Blurred preview of your photo" />
          <p>Photo status: {photo.approvalStatus.toLowerCase()}</p>
        </li>)}
      </ul>}
      {profileExists && (photos.length > 0 || error) && <div className="photo-actions">
        <button type="button" className="secondary-button" disabled={locked}
          onClick={() => setRefreshCount(count => count + 1)}>Refresh previews</button>
      </div>}
      {photo.error && <p id="profile-photo-error" role="alert" className="error">{photo.error}</p>}
      {error && <p role="alert" className="error">{error}</p>}
    </section>
  )
}

async function readQueue(signal?: AbortSignal) {
  const [photos, profiles, entries] = await Promise.all([
    readPhotoApi<PhotoReview[]>('/api/admin/photos/pending', signal),
    readPhotoApi<ProfileReview[]>('/api/admin/profiles/pending', signal),
    readPhotoApi<AuditEntry[]>('/api/admin/audit', signal),
  ])
  return { photos, profiles, entries }
}

export function AdminReview() {
  const [{ photos, profiles, entries }, setQueue] = useState<{
    photos: PhotoReview[]; profiles: ProfileReview[]; entries: AuditEntry[]
  }>({ photos: [], profiles: [], entries: [] })
  const [loading, setLoading] = useState(true)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [status, setStatus] = useState('')
  const [reasons, setReasons] = useState<Record<string, string>>({})

  useEffect(() => {
    const controller = new AbortController()
    void readQueue(controller.signal).then(queue => {
      if (!controller.signal.aborted) setQueue(queue)
    }).catch(failure => {
      if (!controller.signal.aborted) setError(photoErrorMessage(failure))
    }).finally(() => {
      if (!controller.signal.aborted) setLoading(false)
    })
    return () => controller.abort()
  }, [])

  async function run(action: () => Promise<void>, notice: string) {
    setBusy(true)
    setError('')
    setStatus('')
    try {
      await action()
      setStatus(notice)
      setQueue(await readQueue())
    } catch (failure) {
      setError(photoErrorMessage(failure))
    } finally {
      setBusy(false)
    }
  }

  function controls(kind: 'photos' | 'profiles', id: string, canApprove = true) {
    const reason = reasons[id] ?? ''
    function decide(status: 'APPROVED' | 'REJECTED') {
      void run(() => writePhotoApi('/api/admin/' + kind + '/' + id, 'PATCH', JSON.stringify({ status, reason })),
        status === 'APPROVED' ? 'Approved.' : 'Rejected.')
    }
    return (
      <>
        <label htmlFor={'reason-' + id}>Rejection reason</label>
        <textarea id={'reason-' + id} maxLength={500} value={reason}
          onChange={event => setReasons(previous => ({ ...previous, [id]: event.target.value }))} />
        <div className="photo-actions">
          <button type="button" disabled={busy || !canApprove} onClick={() => decide('APPROVED')}>Approve</button>
          <button type="button" className="secondary-button" disabled={busy || !reason.trim()}
            onClick={() => decide('REJECTED')}>Reject</button>
        </div>
      </>
    )
  }

  return (
    <>
      <h1 id="page-title">Review queue</h1>
      <button type="button" className="secondary-button" disabled={busy || loading}
        onClick={() => void run(async () => {}, 'Review queue refreshed.')}>Refresh queue and previews</button>
      {loading ? <p role="status">Loading review queue…</p> : (
        <>
          <h2>Pending photos</h2>
          {!photos.length && <p>No photos awaiting review.</p>}
          <ul className="photo-grid">
            {photos.map(photo => <li key={photo.id}>
              <h3>{photo.fullName}</h3>
              <PreviewImage url={photo.previewUrl} alt="Watermarked review photo" />
              {controls('photos', photo.id)}
            </li>)}
          </ul>
          <h2>Pending profiles</h2>
          {!profiles.length && <p>No profiles awaiting review.</p>}
          <ul className="photo-grid">
            {profiles.map(profile => <li key={profile.id}>
              <h3>{profile.fullName}</h3>
              <p>{profile.gender.toLowerCase()} · {profile.dateOfBirth} · {profile.maritalStatus}</p>
              <p>{profile.city} · {profile.education} · {profile.occupation}</p>
              {profile.aboutMe && <p>{profile.aboutMe}</p>}
              {!profile.hasApprovedPhoto && <p>Approve a photo before approving this profile.</p>}
              {!profile.preferencesReady && <p>The member still needs to finish saving their profile or preferences.</p>}
              {controls('profiles', profile.id, profile.hasApprovedPhoto && profile.preferencesReady)}
            </li>)}
          </ul>
          <h2>Recent admin activity</h2>
          {!entries.length && <p>No audit entries yet.</p>}
          <ul className="audit-list">
            {entries.map(entry => <li key={entry.id}>
              <strong>{entry.action.toLowerCase().replaceAll('_', ' ')}</strong>
              {' · '}{new Date(entry.createdAt).toLocaleString()}
              <p>Admin {entry.adminAccountId ?? 'deleted'}{entry.targetId && ' · Target ' + entry.targetId}</p>
              {entry.reason && <p>{entry.reason}</p>}
            </li>)}
          </ul>
        </>
      )}
      {status && <p role="status">{status}</p>}
      {error && <p role="alert" className="error">{error}</p>}
    </>
  )
}
