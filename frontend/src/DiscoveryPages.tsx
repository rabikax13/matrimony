import { useEffect, useState } from 'react'
import type { FormEvent } from 'react'
import { AuthError, checkResponse, csrfHeaders } from './auth'
import SafetyActions from './SafetyActions'
import './DiscoveryPages.css'

type InterestStatus = 'PENDING' | 'ACCEPTED' | 'DECLINED'
type Decision = Exclude<InterestStatus, 'PENDING'>

interface ProfileSummary {
  id: string
  fullName: string
  gender: 'FEMALE' | 'MALE'
  age: number
  maritalStatus: string
  heightCm: number
  city: string
  education: string
  occupation: string
  matchScore: number | null
}

interface InterestLink {
  id: string
  status: InterestStatus
  outgoing: boolean
}

interface InterestRow {
  id: string
  profileId: string
  fullName: string
  city: string
  status: InterestStatus
  createdAt: string
  respondedAt: string | null
}

interface SearchPage {
  profiles: ProfileSummary[]
  nextCursor: string | null
}

interface ProfileDetail {
  profile: ProfileSummary
  aboutMe: string | null
  interest: InterestLink | null
}

type Result<T> =
  | { state: 'loading' }
  | { state: 'ready'; data: T }
  | { state: 'error'; error: unknown }

function useDiscovery<T>(path: string) {
  const [attempt, setAttempt] = useState(0)
  const key = path + '#' + attempt
  const [last, setLast] = useState<{ key: string; result: Result<T> } | null>(null)

  useEffect(() => {
    const controller = new AbortController()
    async function load() {
      try {
        const response = await fetch(path, { signal: controller.signal, cache: 'no-store' })
        await checkResponse(response)
        const data: T = await response.json()
        if (!controller.signal.aborted) setLast({ key, result: { state: 'ready', data } })
      } catch (error) {
        if (!controller.signal.aborted) setLast({ key, result: { state: 'error', error } })
      }
    }
    queueMicrotask(() => {
      if (!controller.signal.aborted) void load()
    })
    return () => controller.abort()
  }, [key, path])

  const result: Result<T> = last?.key === key ? last.result : { state: 'loading' }
  return { result, retry: () => setAttempt(count => count + 1) }
}

async function writeInterest(path: string, method: 'POST' | 'PATCH', payload: object) {
  const headers = await csrfHeaders()
  headers.set('Content-Type', 'application/json')
  const response = await fetch(path, { method, headers, body: JSON.stringify(payload) })
  await checkResponse(response)
}

function RateLimitPanel({ retryAt, retry }: { retryAt: number | null; retry: () => void }) {
  const [now, setNow] = useState(Date.now)
  const seconds = retryAt === null ? 0 : Math.max(0, Math.ceil((retryAt - now) / 1000))

  useEffect(() => {
    if (retryAt === null) return
    const interval = window.setInterval(() => {
      const current = Date.now()
      setNow(current)
      if (current >= retryAt) window.clearInterval(interval)
    }, 250)
    return () => window.clearInterval(interval)
  }, [retryAt])

  return <div className="discovery-state">
    <h2>Too many requests</h2>
    <p role="alert">You’ve reached the limit for this action.</p>
    {seconds > 0
      ? <p>Try again in {seconds} {seconds === 1 ? 'second' : 'seconds'}.</p>
      : <p role="status">You can try again now.</p>}
    <button type="button" className="secondary-button" disabled={seconds > 0} onClick={retry}>Try again</button>
  </div>
}

function ErrorPanel({ error, retry }: { error: unknown; retry: () => void }) {
  const approvalRequired = error instanceof AuthError && error.body.code === 'PROFILE_APPROVAL_REQUIRED'
  const signedOut = error instanceof AuthError && error.status === 401
  const unavailable = error instanceof AuthError && error.body.code === 'PROFILE_NOT_FOUND'

  if (error instanceof AuthError && error.status === 429) {
    return <RateLimitPanel retryAt={error.retryAt} retry={retry} />
  }
  return (
    <div className="discovery-state" role="alert">
      <h2>{approvalRequired ? 'Profile approval required' : unavailable ? 'Profile unavailable' : 'Couldn’t load this page'}</h2>
      <p>{approvalRequired ? 'You can search and use interests once your profile is approved.' : errorText(error)}</p>
      {approvalRequired ? <a href="/account">View profile status</a>
        : signedOut ? <a href="/login">Sign in again</a>
          : unavailable ? <a href="/search">Back to search</a>
            : <button type="button" className="secondary-button" onClick={retry}>Try again</button>}
    </div>
  )
}

function errorText(error: unknown) {
  return error instanceof AuthError ? error.message : 'The connection failed. Please try again.'
}

function Initials({ name }: { name: string }) {
  const initials = name.trim().split(/\s+/).slice(0, 2).map(part => Array.from(part)[0]).join('').toLocaleUpperCase()
  return <span className="discovery-initials" aria-hidden="true">{initials}</span>
}

function Score({ score }: { score: number | null | undefined }) {
  return score == null ? null : <span className="discovery-score">{score}% match</span>
}

const filterFields = [
  { name: 'gender', label: 'Gender' },
  { name: 'city', label: 'City', maxLength: 100 },
  { name: 'minAge', label: 'Minimum age', min: 18, max: 150 },
  { name: 'maxAge', label: 'Maximum age', min: 18, max: 150 },
  { name: 'minHeightCm', label: 'Minimum height (cm)', min: 50, max: 275 },
  { name: 'maxHeightCm', label: 'Maximum height (cm)', min: 50, max: 275 },
  { name: 'education', label: 'Education', maxLength: 150 },
  { name: 'maritalStatus', label: 'Marital status', maxLength: 50 },
]

function currentFilters() {
  const input = new URLSearchParams(window.location.search)
  const filters = new URLSearchParams()
  for (const { name } of filterFields) {
    const value = input.get(name)
    if (value) filters.set(name, value)
  }
  return filters
}

export function ProfileSearch() {
  const [filters] = useState(currentFilters)
  const [cursors, setCursors] = useState<string[]>([])
  const query = new URLSearchParams(filters)
  const filterSuffix = filters.size ? '?' + filters : ''
  if (cursors.length) query.set('cursor', cursors[cursors.length - 1])
  const { result, retry } = useDiscovery<SearchPage>('/api/search?' + query)
  const fieldErrors = result.state === 'error' && result.error instanceof AuthError ? result.error.body.fieldErrors : undefined

  function search(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const values = new URLSearchParams()
    for (const [name, value] of new FormData(event.currentTarget)) {
      if (typeof value === 'string' && value.trim()) values.set(name, value.trim())
    }
    window.location.assign(values.size ? '/search?' + values : '/search')
  }

  return (
    <>
      <h1 id="page-title">Search profiles</h1>
      <div className="discovery-search-layout">
        <form className="discovery-panel discovery-filters" onSubmit={search} aria-labelledby="discovery-filters">
          <h2 id="discovery-filters">Filters</h2>
          <div className="discovery-fields">
            {filterFields.map(({ name, label, min, max, maxLength }) => {
              const error = fieldErrors?.[name]?.[0]
              const props = {
                id: 'search-' + name, name, defaultValue: filters.get(name) ?? '',
                'aria-invalid': Boolean(error), 'aria-describedby': error ? 'search-' + name + '-error' : undefined,
              }
              return <div key={name} className={min === undefined ? 'wide-field' : undefined}>
                <label htmlFor={props.id}>{label}</label>
                {name === 'gender' ? <select {...props}>
                  <option value="">Any</option>
                  <option value="FEMALE">Woman</option>
                  <option value="MALE">Man</option>
                </select> : <input {...props} type={min === undefined ? 'text' : 'number'} min={min} max={max}
                  maxLength={maxLength} />}
                {error && <p className="error" id={props.id + '-error'}>{error}</p>}
              </div>
            })}
          </div>
          <div className="discovery-actions">
            <button>Apply filters</button>
            {filters.size > 0 && <a href="/search">Clear filters</a>}
          </div>
        </form>
        <section aria-label="Search results" aria-busy={result.state === 'loading'}>
          {result.state === 'loading' ? <p className="discovery-state" role="status">Loading profiles…</p>
            : result.state === 'error' ? <ErrorPanel error={result.error} retry={retry} />
              : result.data.profiles.length === 0 ? <div className="discovery-state" role="status">
                <h2>{filters.size ? 'No profiles match these filters' : 'No profiles available yet'}</h2>
                {filters.size > 0 && <p>Clear a filter to see more profiles.</p>}
              </div>
                : <>
                  <div className="discovery-results-heading">
                    <h2>Results</h2>
                    <p>Page {cursors.length + 1}</p>
                  </div>
                  <ul className="discovery-results">
                    {result.data.profiles.map(profile => <li className="discovery-panel discovery-result" key={profile.id}>
                      <Initials name={profile.fullName} />
                      <div>
                        <h3><a href={'/profiles/' + profile.id + filterSuffix}>{profile.fullName}</a></h3>
                        <p>{profile.age} years · {profile.city}</p>
                        <p>{profile.occupation} · {profile.education}</p>
                      </div>
                      <Score score={profile.matchScore} />
                    </li>)}
                  </ul>
                </>}
          {result.state === 'ready' && (cursors.length > 0 || result.data.nextCursor) &&
            <nav className="discovery-actions discovery-pagination" aria-label="Search pages">
              <button type="button" className="secondary-button" disabled={!cursors.length}
                onClick={() => setCursors(previous => previous.slice(0, -1))}>Previous page</button>
              <button type="button" disabled={!result.data.nextCursor} onClick={() => {
                const cursor = result.data.nextCursor
                if (cursor) setCursors(previous => [...previous, cursor])
              }}>Next page</button>
            </nav>}
        </section>
      </div>
    </>
  )
}

function InterestStatusText({ status, outgoing }: { status: InterestStatus; outgoing: boolean }) {
  const label = status === 'PENDING' ? (outgoing ? 'Interest sent' : 'Interest received')
    : status === 'ACCEPTED' ? 'Accepted' : 'Declined'
  return <span className="interest-status" data-status={status}>{label}</span>
}

function DecisionButtons({ disabled, decide }: { disabled: boolean; decide: (decision: Decision) => void }) {
  return (
    <div className="discovery-actions">
      <button type="button" disabled={disabled} onClick={() => decide('ACCEPTED')}>Accept</button>
      <button type="button" className="secondary-button" disabled={disabled} onClick={() => decide('DECLINED')}>Decline</button>
    </div>
  )
}

function useInterestChange(reload: () => void) {
  const [busy, setBusy] = useState(false)
  const [message, setMessage] = useState<{ error: boolean; text: string } | null>(null)

  async function run(path: string, method: 'POST' | 'PATCH', payload: object, notice: string) {
    if (busy) return
    setBusy(true)
    setMessage(null)
    try {
      await writeInterest(path, method, payload)
      setMessage({ error: false, text: notice })
      reload()
    } catch (error) {
      setMessage({ error: true, text: errorText(error) })
      if (error instanceof AuthError && (error.status === 404 || error.status === 409)) reload()
    } finally {
      setBusy(false)
    }
  }

  function decide(id: string, status: Decision) {
    return run('/api/interests/' + id, 'PATCH', { status }, status === 'ACCEPTED' ? 'Interest accepted.' : 'Interest declined.')
  }

  return { busy, message, run, decide }
}

export function ProfileView({ profileId }: { profileId: string }) {
  const { result, retry } = useDiscovery<ProfileDetail>('/api/profiles/' + encodeURIComponent(profileId))
  const change = useInterestChange(retry)
  const filters = currentFilters()

  if (result.state === 'loading') {
    return <><h1 id="page-title">Profile</h1><p className="discovery-state" role="status">Loading profile…</p></>
  }
  if (result.state === 'error') {
    return <><h1 id="page-title">Profile</h1><ErrorPanel error={result.error} retry={retry} /></>
  }

  const { profile, aboutMe, interest } = result.data
  const facts = [
    ['Age', profile.age + ' years'], ['Gender', profile.gender === 'FEMALE' ? 'Woman' : 'Man'],
    ['Height', profile.heightCm + ' cm'], ['Marital status', profile.maritalStatus],
    ['City', profile.city], ['Education', profile.education], ['Occupation', profile.occupation],
  ]

  return (
    <>
      <a className="discovery-back" href={filters.size ? '/search?' + filters : '/search'}>Back to search</a>
      <article className="discovery-panel discovery-profile">
        <div className="discovery-profile-top">
          <Initials name={profile.fullName} />
          <div><h1 id="page-title">{profile.fullName}</h1><p>{profile.city}</p></div>
          <Score score={profile.matchScore} />
        </div>
        <div className="discovery-profile-body">
          <section aria-label="Profile details">
            <h2>Profile details</h2>
            <dl className="discovery-facts">
              {facts.map(([label, value]) => <div key={label}><dt>{label}</dt><dd>{value}</dd></div>)}
            </dl>
            {aboutMe && <><h2>About me</h2><p className="discovery-about">{aboutMe}</p></>}
          </section>
          <section className="discovery-interest-action" aria-label="Interest">
            <h2>Interest</h2>
            {interest ? <>
              <InterestStatusText status={interest.status} outgoing={interest.outgoing} />
              {interest.status === 'PENDING' && !interest.outgoing && <DecisionButtons disabled={change.busy}
                decide={status => void change.decide(interest.id, status)} />}
              {interest.status === 'ACCEPTED' && <a className="primary-link" href={'/chats/' + interest.id}>Open chat</a>}
              <a href={interest.outgoing ? '/interests?view=sent' : '/interests'}>View interests</a>
            </> : <button type="button" disabled={change.busy} onClick={() => void change.run(
              '/api/interests', 'POST', { profileId }, 'Interest sent.',
            )}>Send interest</button>}
            {change.message && <p className={change.message.error ? 'error' : undefined}
              role={change.message.error ? 'alert' : 'status'}>{change.message.text}</p>}
          </section>
        </div>
        <SafetyActions profileId={profile.id} name={profile.fullName} returnTo="/search" />
      </article>
    </>
  )
}

export function InterestsPage() {
  const outgoing = new URLSearchParams(window.location.search).get('view') === 'sent'
  const { result, retry } = useDiscovery<InterestRow[]>('/api/interests/' + (outgoing ? 'sent' : 'received'))
  const change = useInterestChange(retry)
  const awaitingResponse = !outgoing && result.state === 'ready'
    ? result.data.filter(interest => interest.status === 'PENDING').length : 0

  return (
    <>
      <h1 id="page-title">Interests</h1>
      <div className="interest-toolbar">
        <nav className="interest-tabs" aria-label="Interest folders">
          <a href="/interests" aria-current={outgoing ? undefined : 'page'}>Received</a>
          <a href="/interests?view=sent" aria-current={outgoing ? 'page' : undefined}>Sent</a>
        </nav>
        {result.state !== 'error' && <button type="button" className="secondary-button"
          disabled={result.state === 'loading' || change.busy} onClick={retry}>Refresh interests</button>}
      </div>
      {awaitingResponse > 0 && <p className="interest-count" role="status">
        {awaitingResponse === 1 ? '1 interest awaiting your response' : awaitingResponse + ' interests awaiting your response'}
      </p>}
      {change.message && <p className={change.message.error ? 'error' : undefined}
        role={change.message.error ? 'alert' : 'status'}>{change.message.text}</p>}
      {result.state === 'loading' ? <p className="discovery-state" role="status">Loading interests…</p>
        : result.state === 'error' ? <ErrorPanel error={result.error} retry={retry} />
          : result.data.length === 0 ? <div className="discovery-state" role="status">
            <h2>{outgoing ? 'No interests sent yet' : 'No interests received yet'}</h2>
            <a href="/search">Search profiles</a>
          </div>
            : <ul className="discovery-results" aria-label={outgoing ? 'Sent interests' : 'Received interests'}>
              {result.data.map(interest => <li className="discovery-panel discovery-result interest-row" key={interest.id}>
                <Initials name={interest.fullName} />
                <div>
                  <h3><a href={'/profiles/' + interest.profileId}>{interest.fullName}</a></h3>
                  <p>{interest.city}</p>
                </div>
                <div className="interest-row-actions">
                  <InterestStatusText status={interest.status} outgoing={outgoing} />
                  {!outgoing && interest.status === 'PENDING' && <DecisionButtons disabled={change.busy}
                    decide={status => void change.decide(interest.id, status)} />}
                  {interest.status === 'ACCEPTED' && <a className="primary-link" href={'/chats/' + interest.id}>Open chat</a>}
                </div>
              </li>)}
            </ul>}
    </>
  )
}
