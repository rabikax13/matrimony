import { AuthError, checkResponse, csrfHeaders } from './auth'

export interface PhotoSelection {
  file: File | null
  error?: string
}

export async function readPhotoApi<T>(path: string, signal?: AbortSignal): Promise<T> {
  const response = await fetch(path, { signal, cache: 'no-store' })
  await checkResponse(response)
  return response.json()
}

export async function writePhotoApi(path: string, method: 'POST' | 'PATCH', body?: FormData | string) {
  const headers = await csrfHeaders()
  if (typeof body === 'string') headers.set('Content-Type', 'application/json')
  await checkResponse(await fetch(path, { method, headers, body }))
}

export function uploadPhoto(file: File) {
  const form = new FormData()
  form.set('file', file)
  return writePhotoApi('/api/photos', 'POST', form)
}

export function photoErrorMessage(error: unknown) {
  if (error instanceof AuthError && error.status === 404 && !error.body.code) {
    return 'Photo service is unavailable. Restart Spring Boot with the latest backend and try again.'
  }
  return error instanceof Error ? error.message : 'The request failed. Please try again.'
}
