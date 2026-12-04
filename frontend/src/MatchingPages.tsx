import { useState } from 'react'
import type { FormEvent } from 'react'
import { checkResponse, csrfHeaders } from './auth'
import { errorText, useDiscovery } from './useDiscovery'
import { ErrorPanel } from './DiscoveryError'
import './MatchingPages.css'

const api = '/api/matching'
const stars = [
  'Aswini', 'Bharani', 'Karthigai', 'Rohini', 'Mirugasirisham', 'Thiruvathirai',
  'Punarpoosam', 'Poosam', 'Ayilyam', 'Magam', 'Pooram', 'Uthiram', 'Hastham',
  'Chithirai', 'Swathi', 'Visakam', 'Anusham', 'Kettai', 'Moolam', 'Pooradam',
  'Uthiradam', 'Thiruvonam', 'Avittam', 'Sathayam', 'Poorattathi', 'Uthirattathi', 'Revathi',
]

interface Settings {
  birthStar: number | null
  birthPada: number | null
  shareVisits: boolean
}

interface MatchingProfile {
  profileId: string
  fullName: string
  city: string
}
interface SavedSearch {
  id: string
  name: string
  filters: Record<string, string | number | null>
}
interface Dashboard {
  settings: Settings
  shortlist: MatchingProfile[]
  savedSearches: SavedSearch[]
  visitors: (MatchingProfile & { viewedAt: string })[]
  shortlistExportAvailable: boolean
}

interface Direction {
  percent: number
  matched: number
  criteria: { field: string; matches: boolean }[]
}
export interface Compatibility {
  mutualPercent: number | null
  yours: Direction | null
  theirs: Direction | null
}
export interface Porutham {
  status: 'READY' | 'DETAILS_REQUIRED' | 'TRADITIONAL_PAIR_REQUIRED'
  agrees: number
  checks: { name: string; grade: 'AGREES' | 'MODERATE' | 'REVIEW'; explanation: string }[]
}

async function write(path: string, method: 'PUT' | 'POST' | 'DELETE', body?: object) {
  const headers = await csrfHeaders()
  if (body) headers.set('Content-Type', 'application/json')
  await checkResponse(await fetch(api + path, { method, headers, body: body && JSON.stringify(body) }))
}

function useChange() {
  const [busy, setBusy] = useState(false)
  const [notice, setNotice] = useState<{ text: string; error: boolean } | null>(null)

  async function run(action: () => Promise<void>, success: string) {
    setBusy(true)
    setNotice(null)
    try {
      await action()
      setNotice({ text: success, error: false })
    } catch (error) {
      setNotice({ text: errorText(error), error: true })
    } finally {
      setBusy(false)
    }
  }

  function validation(text: string) {
    setNotice({ text, error: true })
  }

  return {
    busy, run, validation,
    status: notice && <p className={notice.error ? 'error' : undefined}
      role={notice.error ? 'alert' : 'status'}>{notice.text}</p>,
  }
}

function searchLink(filters: SavedSearch['filters']) {
  const query = new URLSearchParams()
  for (const [name, value] of Object.entries(filters)) {
    if (value !== null && name !== 'cursor' && name !== 'size') query.set(name, String(value))
  }
  return query.size ? '/search?' + query : '/search'
}

export function SaveSearchForm({ filters }: { filters: URLSearchParams }) {
  const change = useChange()
  function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const name = String(new FormData(event.currentTarget).get('searchName') ?? '').trim()
    if (!name) return change.validation('Enter a name for this search.')
    const savedFilters = Object.fromEntries([...filters].map(([key, value]) =>
      [key, key.startsWith('min') || key.startsWith('max') ? Number(value) : value]))
    void change.run(() => write('/searches', 'POST', { name, filters: savedFilters }), 'Search saved.')
  }
  return <form className="discovery-panel matching-save-search" onSubmit={save} aria-label="Save these filters">
    <h2>Save this search</h2>
    <label htmlFor="search-name">Search name</label>
    <input id="search-name" name="searchName" required maxLength={80} />
    <button className="secondary-button" disabled={change.busy}>Save search</button>
    {change.status}
    <a href="/matching#saved-searches">View saved searches</a>
  </form>
}

export function ShortlistControl({ profileId, initial }: { profileId: string; initial: boolean }) {
  const [saved, setSaved] = useState(initial)
  const change = useChange()
  function toggle() {
    void change.run(async () => {
      await write('/shortlist/' + profileId, saved ? 'DELETE' : 'PUT')
      setSaved(!saved)
    }, saved ? 'Removed from your shortlist.' : 'Added to your shortlist.')
  }
  return <div className="matching-profile-action">
    <button type="button" className="secondary-button" onClick={toggle} disabled={change.busy}>
      {saved ? 'Remove from shortlist' : 'Shortlist'}
    </button>
    {change.status}
  </div>
}

export function MatchingHome() {
  const { result, retry } = useDiscovery<Dashboard>(api)
  if (result.state === 'loading') return <><h1 id="page-title">Matching</h1><p role="status">Loading matching…</p></>
  if (result.state === 'error') return <><h1 id="page-title">Matching</h1><ErrorPanel error={result.error} retry={retry} /></>
  return <MatchingDashboard data={result.data} />
}

function MatchingDashboard({ data }: { data: Dashboard }) {
  const [shortlist, setShortlist] = useState(data.shortlist)
  const [searches, setSearches] = useState(data.savedSearches)
  const settings = useChange()
  const lists = useChange()

  function saveSettings(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = new FormData(event.currentTarget)
    const birthStar = Number(form.get('birthStar')) || null
    const birthPada = Number(form.get('birthPada')) || null
    if ((birthStar === null) !== (birthPada === null)) {
      return settings.validation('Choose both the birth star and pada, or clear both.')
    }
    void settings.run(() => write('/settings', 'PUT', { birthStar, birthPada, shareVisits: form.has('shareVisits') }),
      'Matching settings saved.')
  }

  return <>
    <h1 id="page-title">Matching</h1>
    {lists.status}
    <div className="matching-grid">
      <section className="discovery-panel matching-panel" aria-labelledby="shortlist-title">
        <h2 id="shortlist-title">Shortlist</h2>
        {data.shortlistExportAvailable
          ? <a href="/api/billing/shortlist.csv" download="shortlist.csv">Download shortlist CSV</a>
          : <a href="/plans">Download shortlist with Plus</a>}
        {shortlist.length === 0 ? <p>No shortlisted profiles yet. <a href="/search">Search profiles</a></p>
          : <ul className="matching-list">{shortlist.map(profile => <li key={profile.profileId}>
            <div><a href={'/profiles/' + profile.profileId}>{profile.fullName}</a><p>{profile.city}</p></div>
            <button className="secondary-button" type="button" disabled={lists.busy} aria-label={'Remove ' + profile.fullName}
              onClick={() => void lists.run(async () => {
                await write('/shortlist/' + profile.profileId, 'DELETE')
                setShortlist(items => items.filter(item => item.profileId !== profile.profileId))
              }, 'Removed from your shortlist.')}>Remove</button>
          </li>)}</ul>}
      </section>
      <section className="discovery-panel matching-panel" id="saved-searches" aria-labelledby="saved-searches-title">
        <h2 id="saved-searches-title">Saved searches</h2>
        {searches.length === 0 ? <p>No saved searches yet. <a href="/search">Set filters on Search</a></p>
          : <ul className="matching-list">{searches.map(search => <li key={search.id}>
            <a href={searchLink(search.filters)}>{search.name}</a>
            <button className="secondary-button" type="button" disabled={lists.busy} aria-label={'Remove ' + search.name}
              onClick={() => void lists.run(async () => {
                await write('/searches/' + search.id, 'DELETE')
                setSearches(items => items.filter(item => item.id !== search.id))
              }, 'Saved search removed.')}>Remove</button>
          </li>)}</ul>}
      </section>
      <section className="discovery-panel matching-panel" aria-labelledby="visitors-title">
        <h2 id="visitors-title">Who viewed me</h2>
        <p>Only members who chose to share their visits appear here.</p>
        {data.visitors.length === 0 ? <p>No shared visits yet.</p>
          : <ul className="matching-list">{data.visitors.map(profile => <li key={profile.profileId}>
            <div><a href={'/profiles/' + profile.profileId}>{profile.fullName}</a><p>{profile.city}</p></div>
            <time dateTime={profile.viewedAt}>{new Date(profile.viewedAt).toLocaleDateString()}</time>
          </li>)}</ul>}
      </section>
      <section className="discovery-panel matching-panel" id="matching-settings" aria-labelledby="matching-settings-title">
        <h2 id="matching-settings-title">Matching settings</h2>
        <form className="matching-settings" onSubmit={saveSettings}>
          <p>Use the nakshatra and pada from your birth chart. When both members save these details, both can see the traditional porutham result.</p>
          <div className="matching-inputs">
            <div><label htmlFor="birth-star">Birth star (nakshatra)</label>
              <select id="birth-star" name="birthStar" defaultValue={data.settings.birthStar ?? ''}>
                <option value="">Choose a birth star</option>
                {stars.map((star, index) => <option key={star} value={index + 1}>{star}</option>)}
              </select></div>
            <div><label htmlFor="birth-pada">Pada</label>
              <select id="birth-pada" name="birthPada" defaultValue={data.settings.birthPada ?? ''}>
                <option value="">Choose a pada</option>
                {[1, 2, 3, 4].map(pada => <option key={pada}>{pada}</option>)}
              </select></div>
          </div>
          <label className="matching-toggle"><input name="shareVisits" type="checkbox" defaultChecked={data.settings.shareVisits} />
            Share my profile visits</label>
          <p>Turning this off removes the visits you previously shared. Clear both birth details to stop sharing porutham results.</p>
          <button disabled={settings.busy}>Save matching settings</button>
          {settings.status}
        </form>
      </section>
    </div>
  </>
}

function DirectionDetails({ title, result }: { title: string; result: Direction | null }) {
  return <div>
    <h3>{title}</h3>
    {result ? <>
      <p><strong>{result.percent}%</strong> · {result.matched} of {result.criteria.length} criteria match</p>
      <ul className="matching-criteria">{result.criteria.map(criterion => <li key={criterion.field}>
        <span>{criterion.field}</span><span>{criterion.matches ? 'Matches' : 'Differs'}</span>
      </li>)}</ul>
    </> : <p>No scoring preferences set.</p>}
  </div>
}

const grades = { AGREES: 'Agrees', MODERATE: 'Moderate', REVIEW: 'Review' }

export function CompatibilityPanel({ score, porutham }: { score: Compatibility; porutham: Porutham }) {
  return <div className="matching-grid matching-comparison">
    <section className="discovery-panel matching-panel" aria-labelledby="mutual-match-title">
      <h2 id="mutual-match-title">Mutual preference match</h2>
      {score.mutualPercent === null ? <p>A mutual score is available when both members set preferences.</p>
        : <p className="matching-result"><strong>{score.mutualPercent}%</strong> mutual match</p>}
      <p>Each member’s score uses the preferences they filled in. The mutual score averages both sides with equal weight.</p>
      <div className="matching-inputs">
        <DirectionDetails title="Your preferences" result={score.yours} />
        <DirectionDetails title="Their preferences" result={score.theirs} />
      </div>
      <a href="/preferences">Edit my preferences</a>
    </section>
    <section className="discovery-panel matching-panel" aria-labelledby="porutham-title">
      <h2 id="porutham-title">Horoscope matching (porutham)</h2>
      {porutham.status === 'READY' ? <>
        <p className="matching-result"><strong>{porutham.agrees} of {porutham.checks.length}</strong> agree</p>
        <p>The traditional birth-star comparison is separate from your preference score.</p>
        <details>
          <summary>See all ten checks</summary>
          <ul className="matching-checks">{porutham.checks.map(check => <li key={check.name}>
            <div><strong>{check.name}</strong><span data-grade={check.grade}>{grades[check.grade]}</span></div>
            <p>{check.explanation}</p>
          </li>)}</ul>
        </details>
      </> : <p>{porutham.status === 'DETAILS_REQUIRED'
        ? 'Porutham appears after both members save their birth star and pada.'
        : 'This traditional method uses a bride and groom birth-star comparison.'}</p>}
      <a href="/matching#matching-settings">Edit my birth details</a>
    </section>
  </div>
}
