import { useCallback, useEffect, useRef, useState } from 'react'
import type { FormEvent } from 'react'
import { AuthError, checkResponse } from './auth'
import { CallPanel } from './CallPanel'
import { useChatCall } from './useChatCall'
import type { CallSignal } from './useChatCall'
import './ChatPages.css'

interface Room {
  id: string
  myProfileId: string
  otherProfileId: string
  otherName: string
  yourPlus: boolean
  chatAvailable: boolean
}

interface Message {
  id: string
  senderProfileId: string
  text: string
  createdAt: string
}

interface History {
  room: Room
  messages: Message[]
  nextBefore: string | null
}

interface Draft {
  id: string
  text: string
}

type SocketEvent = CallSignal | { type: 'message'; message: Message } | { type: 'error'; message: string }
type Connection = 'connecting' | 'connected' | 'disconnected'

async function readChat<T>(path: string, signal?: AbortSignal): Promise<T> {
  const response = await fetch(path, { signal, cache: 'no-store' })
  await checkResponse(response)
  return response.json()
}

function ChatError({ error, retry }: { error: unknown; retry: () => void }) {
  const code = error instanceof AuthError ? error.body.code : undefined
  if (code === 'PLUS_REQUIRED' || code === 'PAIR_PLUS_REQUIRED') {
    return <div className="discovery-state" role="alert">
      <h2>Chat and calls are part of Plus</h2>
      <p>{error instanceof AuthError && error.message}</p>
      {code === 'PLUS_REQUIRED' ? <a href="/plans">See Plus plans</a>
        : <button type="button" className="secondary-button" onClick={retry}>Check again</button>}
    </div>
  }
  return <div className="discovery-state" role="alert">
    <h2>{code === 'CHAT_UNAVAILABLE' ? 'Chat unavailable' : 'Couldn’t open chat'}</h2>
    <p>{error instanceof AuthError ? error.message : 'The connection failed. Please try again.'}</p>
    {code === 'CHAT_UNAVAILABLE' || code === 'PROFILE_APPROVAL_REQUIRED'
      ? <a href={code === 'CHAT_UNAVAILABLE' ? '/interests' : '/account'}>
        {code === 'CHAT_UNAVAILABLE' ? 'View interests' : 'View profile status'}
      </a>
      : error instanceof AuthError && error.status === 401
        ? <a href="/login">Sign in again</a>
        : <button type="button" className="secondary-button" onClick={retry}>Try again</button>}
  </div>
}

export function ChatList() {
  const [rooms, setRooms] = useState<Room[] | null>(null)
  const [error, setError] = useState<unknown>(null)
  const [attempt, setAttempt] = useState(0)

  useEffect(() => {
    const controller = new AbortController()
    void readChat<Room[]>('/api/chats', controller.signal).then(result => {
      if (!controller.signal.aborted) setRooms(result)
    }).catch(error => {
      if (!controller.signal.aborted) setError(error)
    })
    return () => controller.abort()
  }, [attempt])

  return <>
    <div className="page-intro"><div><h1 id="page-title">Chats</h1>
      <p>Conversations with members whose interests you’ve accepted.</p></div></div>
    {error ? <ChatError error={error} retry={() => { setError(null); setAttempt(n => n + 1) }} />
      : !rooms ? <p role="status" className="discovery-state">Loading chats…</p>
        : rooms.length === 0 ? <div className="discovery-state">
          <h2>No chats yet</h2>
          <p>Accepted interests appear here. Both members need Plus to start chatting.</p>
          <a href="/interests">View interests</a>
        </div>
          : <ul className="chat-room-list">
            {rooms.map(room => <li className="discovery-panel" key={room.id}>
              <a href={'/chats/' + room.id}>
                <span className="chat-initials" aria-hidden="true">{room.otherName.trim().slice(0, 1).toUpperCase()}</span>
                <strong>{room.otherName}</strong>
                {room.chatAvailable ? <span aria-hidden="true">→</span>
                  : <span>{room.yourPlus ? 'Waiting for the other member’s Plus' : 'Plus required'}</span>}
              </a>
            </li>)}
          </ul>}
  </>
}

function mergeMessages(current: Message[], incoming: Message[]) {
  const messages = new Map([...current, ...incoming].map(message => [message.id, message]))
  return [...messages.values()].sort((a, b) =>
    Date.parse(a.createdAt) - Date.parse(b.createdAt) || a.createdAt.localeCompare(b.createdAt) || a.id.localeCompare(b.id))
}

const messageDate = new Intl.DateTimeFormat(undefined, { dateStyle: 'short', timeStyle: 'short' })

export function ChatRoom({ chatId }: { chatId: string }) {
  const api = '/api/chats/' + encodeURIComponent(chatId)
  const [thread, setThread] = useState<History | null>(null)
  const [error, setError] = useState<unknown>(null)
  const [issue, setIssue] = useState('')
  const [attempt, setAttempt] = useState(0)
  const [connection, setConnection] = useState<Connection>('connecting')
  const [text, setText] = useState('')
  const [sending, setSending] = useState(false)
  const [loadingOlder, setLoadingOlder] = useState(false)
  const socket = useRef<WebSocket | null>(null)
  const sendCall = useCallback((signal: CallSignal) => {
    if (socket.current?.readyState !== WebSocket.OPEN) return false
    try {
      socket.current.send(JSON.stringify(signal))
      return true
    } catch {
      return false
    }
  }, [])
  const call = useChatCall(api, sendCall)
  const { receive, socketClosed } = call
  const pending = useRef<Draft | null>(null)
  const composer = useRef<HTMLTextAreaElement>(null)
  const history = useRef<HTMLUListElement>(null)
  const stickToBottom = useRef(true)

  useEffect(() => {
    const controller = new AbortController()
    let channel: WebSocket | undefined

    function acknowledge(messages: Message[]) {
      if (pending.current && messages.some(message => message.id === pending.current?.id)) {
        pending.current = null
        setText('')
        setSending(false)
      }
    }

    async function open() {
      try {
        const snapshot = await readChat<History>(api + '/messages', controller.signal)
        if (controller.signal.aborted) return
        setThread(snapshot)
        acknowledge(snapshot.messages)

        const url = new URL(api + '/socket', window.location.href)
        url.protocol = url.protocol === 'https:' ? 'wss:' : 'ws:'
        channel = new WebSocket(url)
        socket.current = channel
        channel.onopen = () => {
          if (controller.signal.aborted) return
          setConnection('connected')
          // A second read catches messages saved between the initial history read and the handshake.
          void readChat<History>(api + '/messages', controller.signal).then(latest => {
            if (controller.signal.aborted) return
            setThread(current => current ? { ...current, messages: mergeMessages(current.messages, latest.messages) } : latest)
            acknowledge(latest.messages)
          }).catch(() => {
            if (!controller.signal.aborted) setIssue('Couldn’t refresh the conversation. Reconnect to try again.')
          })
        }
        channel.onmessage = (event: MessageEvent<string>) => {
          if (controller.signal.aborted) return
          const data: SocketEvent = JSON.parse(event.data)
          if (data.type === 'call') {
            receive(data)
          } else if (data.type === 'message') {
            setThread(current => current && { ...current, messages: mergeMessages(current.messages, [data.message]) })
            acknowledge([data.message])
          } else if (data.type === 'error') {
            pending.current = null
            setIssue(data.message)
            setSending(false)
            composer.current?.focus()
          }
        }
        channel.onclose = event => {
          if (controller.signal.aborted) return
          socketClosed()
          setConnection('disconnected')
          setSending(false)
          if (event.code === 1008) setIssue('Your session or chat access has changed. Reconnect to check access.')
          void readChat<History>(api + '/messages', controller.signal).catch(failure => {
            if (!controller.signal.aborted && failure instanceof AuthError &&
              (failure.status === 401 || failure.status === 403 || failure.body.code === 'CHAT_UNAVAILABLE')) {
              pending.current = null
              setThread(null)
              setError(failure)
            }
          })
        }
      } catch (failure) {
        if (!controller.signal.aborted) {
          setConnection('disconnected')
          setError(failure)
        }
      }
    }
    void open()
    return () => {
      controller.abort()
      if (channel) channel.close()
      if (socket.current === channel) socket.current = null
    }
  }, [api, attempt, receive, socketClosed])

  useEffect(() => {
    if (stickToBottom.current && history.current) history.current.scrollTop = history.current.scrollHeight
  }, [thread?.messages])

  function reconnect() {
    setError(null)
    setIssue('')
    setThread(null)
    setConnection('connecting')
    stickToBottom.current = true
    setAttempt(n => n + 1)
  }

  async function loadOlder() {
    if (!thread?.nextBefore || loadingOlder) return
    setLoadingOlder(true)
    setIssue('')
    try {
      const older = await readChat<History>(api + '/messages?before=' + encodeURIComponent(thread.nextBefore))
      stickToBottom.current = false
      setThread(current => current && { ...current, messages: mergeMessages(current.messages, older.messages), nextBefore: older.nextBefore })
    } catch {
      setIssue('Couldn’t load older messages. Please try again.')
    } finally {
      setLoadingOlder(false)
    }
  }

  function send(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const body = text.trim()
    if (!body || sending || socket.current?.readyState !== WebSocket.OPEN) return
    const draft = pending.current?.text === body ? pending.current : { id: crypto.randomUUID(), text: body }
    pending.current = draft
    stickToBottom.current = true
    try {
      socket.current.send(JSON.stringify(draft))
      setIssue('')
      setSending(true)
    } catch {
      setIssue('Couldn’t send the message. Reconnect and try again.')
      setConnection('disconnected')
    }
  }

  return <>
    <a className="discovery-back" href="/chats">All chats</a>
    <h1 id="page-title">{thread?.room.otherName ?? 'Chat'}</h1>
    {error ? <ChatError error={error} retry={reconnect} />
      : !thread ? <p className="discovery-state" role="status">Loading chat…</p>
        : <div className="discovery-panel chat-panel">
          <div className="chat-tools">
            <p role="status">{connection === 'connected' ? 'Connected' : connection === 'connecting' ? 'Connecting…' : 'Disconnected'}</p>
            <a className="chat-person-link" href={'/profiles/' + thread.room.otherProfileId}>View profile</a>
            {connection === 'disconnected' && <button type="button" className="secondary-button" onClick={reconnect}>Reconnect</button>}
            {thread.nextBefore && <button type="button" className="secondary-button"
              disabled={loadingOlder} onClick={() => void loadOlder()}>Load older messages</button>}
          </div>
          <CallPanel connected={connection === 'connected'} call={call}
            profileId={thread.room.otherProfileId} name={thread.room.otherName} />
          {thread.messages.length === 0 && <p className="chat-empty">No messages yet. Say hello.</p>}
          <ul className="chat-messages" aria-label="Messages" aria-live="polite" ref={history}
            onScroll={event => {
              const panel = event.currentTarget
              stickToBottom.current = panel.scrollHeight - panel.scrollTop - panel.clientHeight < 48
            }}>
            {thread.messages.map(message => <li className={message.senderProfileId === thread.room.myProfileId ? 'own-message' : undefined}
              key={message.id}>
              <div className="chat-message-meta">
                <strong>{message.senderProfileId === thread.room.myProfileId ? 'You' : thread.room.otherName}</strong>
                <time dateTime={message.createdAt}>{messageDate.format(new Date(message.createdAt))}</time>
              </div>
              <p>{message.text}</p>
            </li>)}
          </ul>
          <form className="chat-compose" onSubmit={send}>
            <label htmlFor="chat-message">Message</label>
            <textarea id="chat-message" ref={composer} rows={2} maxLength={1000} value={text}
              readOnly={sending} onChange={event => { setText(event.target.value); setIssue('') }} aria-describedby="chat-message-hint" />
            <p id="chat-message-hint" className="chat-hint">Phone numbers, email addresses, links, and social handles are blocked.</p>
            {issue && <p role="alert" className="error">{issue}</p>}
            <button disabled={connection !== 'connected' || sending || !text.trim()}>{sending ? 'Sending…' : 'Send message'}</button>
          </form>
        </div>}
  </>
}
