import { useCallback, useEffect, useState } from 'react'
import { AuthError, checkResponse } from './auth'

type Result<T> =
  | { state: 'loading' }
  | { state: 'ready'; data: T }
  | { state: 'error'; error: unknown }

export function useDiscovery<T>(path: string) {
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
  const retry = useCallback(() => setAttempt(count => count + 1), [])
  return { result, retry }
}

export function errorText(error: unknown) {
  return error instanceof AuthError ? error.message : 'The connection failed. Please try again.'
}
