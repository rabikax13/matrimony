import { useEffect, useRef, useState } from 'react'
import SafetyActions from './SafetyActions'
import type { useChatCall } from './useChatCall'
import './CallPanel.css'

interface Props {
  connected: boolean
  call: ReturnType<typeof useChatCall>
  profileId: string
  name: string
}

function CallMedia({ stream, video, local }: { stream: MediaStream; video: boolean; local?: boolean }) {
  const audio = useRef<HTMLAudioElement>(null)
  const picture = useRef<HTMLVideoElement>(null)
  const [playBlocked, setPlayBlocked] = useState(false)
  const label = local ? 'Your camera preview' : video ? 'Other member’s video' : 'Other member’s audio'

  useEffect(() => {
    const element = video ? picture.current : audio.current
    if (!element) return
    let cancelled = false
    element.srcObject = stream
    void element.play().catch(() => {
      if (!cancelled) setPlayBlocked(true)
    })
    return () => {
      cancelled = true
      element.srcObject = null
    }
  }, [stream, video])

  return <div className={video ? 'call-video' : 'call-audio'}>
    {video ? <video ref={picture} autoPlay playsInline muted={local} aria-label={label} />
      : <audio ref={audio} autoPlay aria-label={label} />}
    {video && <p>{label}</p>}
    {playBlocked && <button type="button" className="secondary-button" onClick={() => {
      void (video ? picture.current : audio.current)?.play().then(() => setPlayBlocked(false)).catch(() => {})
    }}>Play {video ? 'video' : 'audio'}</button>}
  </div>
}

export function CallPanel({ connected, call, profileId, name }: Props) {
  const current = call.view
  const video = current?.media === 'VIDEO'
  const mediaLabel = video ? 'Video' : 'Voice'
  const status = current?.phase === 'incoming' ? `Incoming ${mediaLabel.toLowerCase()} call`
    : current?.phase === 'ringing' ? `Calling ${name}…`
      : current?.phase === 'connecting' ? 'Connecting call…'
        : current?.phase === 'connected' ? mediaLabel + ' call connected' : call.notice

  return <section className="call-panel" aria-labelledby="calls-title">
    <h2 id="calls-title">Calls</h2>
    {status && <p role="status">{status}</p>}
    {!current ? <div className="discovery-actions">
      <button type="button" className="secondary-button" disabled={!connected} onClick={() => call.start('VOICE')}>Voice call</button>
      <button type="button" className="secondary-button" disabled={!connected} onClick={() => call.start('VIDEO')}>Video call</button>
    </div> : <>
      {(current.remote || (video && current.stream)) && <div className="call-media-grid">
        {current.remote && <CallMedia stream={current.remote} video={video} />}
        {video && current.stream && <CallMedia stream={current.stream} video local />}
      </div>}
      <div className="discovery-actions">
        {current.phase === 'incoming' ? <>
          <button type="button" onClick={call.accept}>Accept call</button>
          <button type="button" className="secondary-button" onClick={call.decline}>Decline call</button>
        </> : <>
          {current.stream && <button type="button" className="secondary-button" onClick={() => call.toggleTrack(false)}>
            {current.muted ? 'Unmute microphone' : 'Mute microphone'}
          </button>}
          {video && current.stream && <button type="button" className="secondary-button" onClick={() => call.toggleTrack(true)}>
            {current.cameraOff ? 'Turn camera on' : 'Turn camera off'}
          </button>}
          <button type="button" className="safety-danger" onClick={call.hangUp}>{current.phase === 'ringing' ? 'Cancel call' : 'End call'}</button>
        </>}
      </div>
    </>}
    <SafetyActions profileId={profileId} name={name} returnTo="/chats" inCall={Boolean(current)} />
  </section>
}
