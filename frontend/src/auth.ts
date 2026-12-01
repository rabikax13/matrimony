export interface Session {
  accountId: string
  role: string
}

interface ApiError {
  message?: string
  fieldErrors?: Record<string, string[]>
}

interface CsrfToken {
  headerName: string
  token: string
}

export class AuthError extends Error {
  readonly body: ApiError

  constructor(body: ApiError, retryAfter: string | null) {
    super(retryAfter ? `Too many requests. Try again in ${retryAfter} seconds.` : body.message || 'The request failed. Please try again.')
    this.body = body
  }
}

async function checkResponse(response: Response) {
  if (!response.ok) {
    const body: ApiError = await response.json().catch(() => ({}))
    throw new AuthError(body, response.headers.get('Retry-After'))
  }
}

export async function readSession(signal?: AbortSignal): Promise<Session | null> {
  const response = await fetch('/api/auth/session', { signal })
  if (response.status === 401) return null
  await checkResponse(response)
  return response.json()
}

type AuthAction = 'signup' | 'resend-otp' | 'verify-otp' | 'login' | 'login/verify-otp' | 'logout'

type AuthBody =
  | { email: string; code?: string }
  | { email: string; consentAccepted: boolean; marriageIntentConfirmed: boolean; consentVersion: string }

export async function postAuth(path: AuthAction, body?: AuthBody) {
  const headers = new Headers()
  if (path === 'login' || path === 'login/verify-otp' || path === 'logout') {
    const csrfResponse = await fetch('/api/auth/csrf', { cache: 'no-store' })
    await checkResponse(csrfResponse)
    const { headerName, token }: CsrfToken = await csrfResponse.json()
    headers.set(headerName, token)
  }
  if (body) headers.set('Content-Type', 'application/json')

  const response = await fetch('/api/auth/' + path, {
    method: 'POST',
    headers,
    body: body ? JSON.stringify(body) : undefined,
  })
  await checkResponse(response)
  return Number(response.headers.get('Retry-After') ?? 0)
}
