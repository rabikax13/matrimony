import { useCallback, useEffect, useRef, useState } from 'react'
import { checkResponse } from './auth'

type Media = 'VOICE' | 'VIDEO'
type Action = 'INVITE' | 'ACCEPT' | 'DECLINE' | 'END' | 'OFFER' | 'ANSWER' | 'ICE'
type Phase = 'incoming' | 'ringing' | 'connecting' | 'connected'

export interface CallSignal {
  type: 'call'
  action: Action
  callId: string
  media?: Media | null
  sdp?: string | null
  candidate?: RTCIceCandidateInit | null
  message?: string | null
}

interface CallView {
  media: Media
  phase: Phase
  stream?: MediaStream
  remote?: MediaStream
  muted: boolean
  cameraOff: boolean
}

interface ActiveCall {
  id: string
  caller: boolean
  view: CallView
  abort: AbortController
  events: Promise<void>
  peer?: RTCPeerConnection
  candidates: RTCIceCandidateInit[]
  deadline?: number
  reconnectTimer?: number
}

function newCall(id: string, media: Media, caller: boolean): ActiveCall {
  return {
    id, caller,
    view: { media, phase: caller ? 'ringing' : 'incoming', muted: false, cameraOff: false },
    abort: new AbortController(), events: Promise.resolve(), candidates: [],
  }
}

function callError(error: unknown) {
  if (error instanceof DOMException && (error.name === 'NotAllowedError' || error.name === 'SecurityError')) {
    return 'Allow microphone access and, for video, camera access in your browser to make a call.'
  }
  if (error instanceof DOMException && ['NotFoundError', 'NotReadableError'].includes(error.name)) {
    return 'The microphone or camera is unavailable. Check your device and try again.'
  }
  return 'The call could not connect. Try again.'
}

export function useChatCall(api: string, send: (signal: CallSignal) => boolean) {
  const active = useRef<ActiveCall | null>(null)
  const [view, setView] = useState<CallView | null>(null)
  const [notice, setNotice] = useState('')

  const signal = useCallback((call: ActiveCall, action: Action, details: Partial<CallSignal> = {}) =>
    send({ ...details, type: 'call', action, callId: call.id }), [send])

  const release = useCallback(() => {
    const call = active.current
    active.current = null
    if (!call) return
    call.abort.abort()
    window.clearTimeout(call.deadline)
    window.clearTimeout(call.reconnectTimer)
    if (call.peer) {
      call.peer.ontrack = null
      call.peer.onconnectionstatechange = null
      call.peer.onicecandidate = null
      call.peer.close()
    }
    call.view.stream?.getTracks().forEach(track => track.stop())
  }, [])

  const finish = useCallback((message: string, notify = false) => {
    if (notify && active.current) signal(active.current, 'END')
    release()
    setView(null)
    setNotice(message)
  }, [release, signal])

  const update = useCallback((call: ActiveCall, patch: Partial<CallView>) => {
    if (active.current !== call) return
    call.view = { ...call.view, ...patch }
    setView(call.view)
  }, [])

  const connect = useCallback(async (call: ActiveCall) => {
    if (call.peer) return
    update(call, { phase: 'connecting' })
    const response = await fetch(api + '/call-config', { cache: 'no-store', signal: call.abort.signal })
    await checkResponse(response)
    const configuration: RTCConfiguration = await response.json()
    if (active.current !== call) return
    const localApp = ['localhost', '127.0.0.1', '[::1]'].includes(window.location.hostname)
    if (!localApp && configuration.iceTransportPolicy !== 'relay') {
      finish('Calling on this site requires a configured media relay.', true)
      return
    }
    if (!navigator.mediaDevices?.getUserMedia || typeof RTCPeerConnection === 'undefined') {
      finish('Calling requires a supported browser on HTTPS or localhost.', true)
      return
    }
    const local = await navigator.mediaDevices.getUserMedia({ audio: true, video: call.view.media === 'VIDEO' })
    if (active.current !== call) {
      local.getTracks().forEach(track => track.stop())
      return
    }
    update(call, { stream: local })
    const peer = new RTCPeerConnection(configuration)
    call.peer = peer
    const remote = new MediaStream()
    peer.ontrack = ({ track }) => {
      if (active.current !== call) return
      remote.addTrack(track)
      update(call, { remote })
    }
    peer.onicecandidate = ({ candidate }) => {
      if (active.current === call && candidate) signal(call, 'ICE', { candidate: candidate.toJSON() })
    }
    peer.onconnectionstatechange = () => {
      if (active.current !== call) return
      window.clearTimeout(call.reconnectTimer)
      if (peer.connectionState === 'connected') {
        window.clearTimeout(call.deadline)
        update(call, { phase: 'connected' })
      } else if (peer.connectionState === 'failed') {
        finish('The media connection failed. Try again.', true)
      } else if (peer.connectionState === 'disconnected') {
        update(call, { phase: 'connecting' })
        call.reconnectTimer = window.setTimeout(() => finish('The media connection was lost.', true), 10000)
      }
    }
    local.getTracks().forEach(track => peer.addTrack(track, local))
    if (call.caller) {
      await peer.setLocalDescription(await peer.createOffer())
      if (active.current === call && !signal(call, 'OFFER', { sdp: peer.localDescription?.sdp })) {
        finish('The chat connection closed.', true)
      }
    }
  }, [api, finish, signal, update])

  const receive = useCallback((incoming: CallSignal) => {
    let call = active.current
    if (incoming.action === 'INVITE' && incoming.media) {
      if (call && call.view.phase !== 'ringing') return
      release()
      call = newCall(incoming.callId, incoming.media, false)
      active.current = call
      setNotice('')
      setView(call.view)
      return
    }
    if (!call || call.id !== incoming.callId) return
    if (incoming.action === 'END') {
      finish(incoming.message || 'Call ended.')
      return
    }
    const session = call
    session.events = session.events.then(async () => {
      if (active.current !== session) return
      if (incoming.action === 'ACCEPT') {
        session.deadline = window.setTimeout(() => finish('The call did not connect in time.', true), 45000)
        await connect(session)
        return
      }

      const peer = session.peer
      if (incoming.action === 'ICE' && incoming.candidate) {
        if (peer?.remoteDescription) await peer.addIceCandidate(incoming.candidate)
        else session.candidates.push(incoming.candidate)
      } else if (peer && incoming.sdp && (incoming.action === 'OFFER' || incoming.action === 'ANSWER')) {
        const offer = incoming.action === 'OFFER'
        await peer.setRemoteDescription({ type: offer ? 'offer' : 'answer', sdp: incoming.sdp })
        for (const candidate of session.candidates.splice(0)) await peer.addIceCandidate(candidate)
        if (offer) {
          await peer.setLocalDescription(await peer.createAnswer())
          if (active.current === session && !signal(session, 'ANSWER', { sdp: peer.localDescription?.sdp })) {
            finish('The chat connection closed.', true)
          }
        }
      }
    }).catch(error => {
      if (active.current === session) finish(callError(error), true)
    })
  }, [connect, finish, release, signal])

  const socketClosed = useCallback(() => {
    if (active.current) finish('Call ended because the chat connection closed.')
  }, [finish])

  useEffect(() => {
    const leave = () => {
      if (active.current) finish('Call ended.', true)
    }
    window.addEventListener('pagehide', leave)
    return () => {
      window.removeEventListener('pagehide', leave)
      release()
    }
  }, [api, finish, release])

  function start(media: Media) {
    if (active.current) return
    if (!navigator.mediaDevices?.getUserMedia || typeof RTCPeerConnection === 'undefined') {
      setNotice('Calling requires a supported browser on HTTPS or localhost.')
      return
    }
    const call = newCall(crypto.randomUUID(), media, true)
    active.current = call
    setNotice('')
    setView(call.view)
    if (!signal(call, 'INVITE', { media })) finish('Reconnect to the chat before calling.')
  }

  function accept() {
    const call = active.current
    if (!call || call.view.phase !== 'incoming') return
    update(call, { phase: 'connecting' })
    if (!signal(call, 'ACCEPT')) finish('Reconnect to the chat to receive another call.')
  }

  function decline() {
    const call = active.current
    if (!call) return
    signal(call, 'DECLINE')
    finish('Call declined.')
  }

  function toggleTrack(video: boolean) {
    const call = active.current
    if (!call?.view.stream) return
    if (video) {
      const cameraOff = !call.view.cameraOff
      call.view.stream.getVideoTracks().forEach(track => { track.enabled = !cameraOff })
      update(call, { cameraOff })
    } else {
      const muted = !call.view.muted
      call.view.stream.getAudioTracks().forEach(track => { track.enabled = !muted })
      update(call, { muted })
    }
  }

  return { view, notice, receive, socketClosed, start, accept, decline, toggleTrack,
    hangUp: () => finish('Call ended.', true) }
}
