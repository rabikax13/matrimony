import { createHmac, randomBytes, randomUUID } from 'node:crypto'
import { request as handshakeRequest } from 'node:http'
import { expect, test } from '@playwright/test'
import type { APIRequestContext, Page } from '@playwright/test'

const mail = process.env.MATRIMONY_E2E_MAIL_URL
const adminKey = process.env.MATRIMONY_E2E_ADMIN_SECRET
const photo = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAGAAAABgCAIAAABt+uBvAAAAsklEQVR4nO3QAQ2DAAAEMVShAg0TiQyc4GIy/hKaVEGP33mlvM+dcsxHBAkSJChkPiJIkCBBIYIECRIkSJAgQYIi5iOCBAkSFCJIkCBBggQJEiQoYj4iSJAgQSGCBAkSJEiQIEGCIuYjggQJEhQiSJAgQYIECRIkKGI+IkiQIEEhggQJEiRIkCBBgiLmI4IECRIUIkiQIEGCBAkSJChiPiJIkCBBIYIECRIkSJAgQV8N+gORfd1nTiRvfAAAAABJRU5ErkJggg==', 'base64')

async function newestCode(request: APIRequestContext, address: string, subject: string) {
  const search = new URL('/api/v1/search', mail)
  search.searchParams.set('query', 'to:' + address)
  let code: string | undefined
  await expect.poll(async () => {
    const inbox = await request.get(search.toString())
    const messages: { ID: string; Subject: string }[] = (await inbox.json()).messages ?? []
    const message = messages.find(item => item.Subject === subject)
    if (!message) return false
    const detail = await request.get(new URL('/api/v1/message/' + message.ID, mail).toString())
    code = (await detail.json()).Text.match(/\b[0-9]{6}\b/)?.[0]
    return Boolean(code)
  }, { message: 'A six-digit code arrived in the isolated mailbox' }).toBe(true)
  if (!code) throw new Error('The test login code was unavailable.')
  return code
}

function authenticatorCode() {
  if (!adminKey) throw new Error('The isolated admin authenticator is unavailable.')
  const alphabet = 'ABCDEFGHIJKLMNOPQRSTUVWXYZ234567'
  const bytes: number[] = []
  let buffer = 0
  let bits = 0
  for (const symbol of adminKey.replace(/=+$/, '')) {
    buffer = (buffer << 5) | alphabet.indexOf(symbol)
    bits += 5
    if (bits >= 8) {
      bits -= 8
      bytes.push((buffer >> bits) & 255)
    }
  }
  const step = Buffer.alloc(8)
  step.writeBigUInt64BE(BigInt(Math.floor(Date.now() / 30_000)))
  const digest = createHmac('sha1', Buffer.from(bytes)).update(step).digest()
  const offset = digest[digest.length - 1] & 15
  return String((digest.readUInt32BE(offset) & 0x7fffffff) % 1_000_000).padStart(6, '0')
}

async function signup(page: Page, email: string) {
  await page.goto('/signup')
  await page.getByLabel('Email address').fill(email)
  await page.getByRole('checkbox', { name: /accept the data-use notice/i }).check()
  await page.getByRole('checkbox', { name: /here to seek marriage/i }).check()
  await page.getByRole('button', { name: 'Send signup code' }).click()
  const code = await newestCode(page.request, email, 'Your Matrimony verification code')
  await page.getByRole('textbox', { name: 'Verification code', exact: true }).fill(code)
  await page.getByRole('button', { name: 'Verify email', exact: true }).click()
  await expect(page).toHaveURL(/\/account$|\/profile$/)
}

async function setupProfile(page: Page, name: string, gender: 'FEMALE' | 'MALE') {
  await page.goto('/profile')
  await page.getByLabel('Name', { exact: true }).fill(name)
  await page.getByLabel('Date of birth').fill('1995-08-20')
  await page.getByLabel('Gender', { exact: true }).selectOption(gender)
  await page.getByLabel('Marital status').fill('Never married')
  await page.getByLabel('Height in cm').fill(gender === 'FEMALE' ? '165' : '177')
  await page.getByLabel('Education').fill('College')
  await page.getByLabel('Occupation').fill('Engineer')
  await page.getByLabel('City', { exact: true }).fill('Chennai')
  await page.getByLabel('Choose photo').setInputFiles({ name: 'test.png', mimeType: 'image/png', buffer: photo })
  await page.getByRole('button', { name: 'Submit profile for review' }).click()
  await expect(page.getByText('Profile submitted for review.', { exact: true })).toBeVisible()
  await expect(page.getByRole('img', { name: 'Blurred preview of your photo' })).toBeVisible()
  await page.getByRole('button', { name: 'Save profile', exact: true }).click()
  await expect(page.getByRole('heading', { name: 'Profile saved', exact: true })).toBeVisible()
  await page.getByRole('link', { name: 'Set partner preferences' }).click()
  await page.getByLabel('Minimum age').fill('25')
  await page.getByLabel('Maximum age').fill('40')
  await page.getByLabel('Preferred location').fill('Chennai')
  await page.getByRole('button', { name: 'Save preferences', exact: true }).click()
  await expect(page.getByRole('heading', { name: 'Preferences saved', exact: true })).toBeVisible()
}

async function approveMembers(admin: Page, names: string[]) {
  const email = 'browser-admin@example.test'
  await admin.goto('/login')
  await admin.getByLabel('Email address').fill(email)
  await admin.getByRole('button', { name: 'Send login code' }).click()
  const code = await newestCode(admin.request, email, 'Your Matrimony login code')
  await admin.getByRole('textbox', { name: 'Login code', exact: true }).fill(code)
  await admin.getByRole('button', { name: 'Verify and sign in', exact: true }).click()
  await admin.getByLabel('Authenticator code').fill(authenticatorCode())
  await admin.getByRole('button', { name: 'Verify administrator' }).click()
  await expect(admin.getByRole('heading', { name: 'Review queue' })).toBeVisible()
  for (const name of names) {
    const matchingRows = admin.getByRole('listitem').filter({
      has: admin.getByRole('heading', { name, exact: true }),
    })
    const photoRow = matchingRows.filter({
      has: admin.getByRole('img', { name: 'Watermarked review photo' }),
    })
    await photoRow.getByRole('button', { name: 'Approve', exact: true }).click()
    await expect(photoRow).toHaveCount(0)
    await matchingRows.getByRole('button', { name: 'Approve', exact: true }).click()
    await expect(matchingRows).toHaveCount(0)
  }
}

async function socketStatus(page: Page, interestId: string, signedIn = true) {
  const url = new URL('/api/chats/' + interestId + '/socket', page.url())
  const cookies = signedIn ? await page.context().cookies(url.href) : []
  return new Promise<number>((resolve, reject) => {
    const handshake = handshakeRequest(url, {
      headers: {
        Origin: url.origin,
        Cookie: cookies.map(cookie => cookie.name + '=' + cookie.value).join('; '),
        Connection: 'Upgrade',
        Upgrade: 'websocket',
        'Sec-WebSocket-Key': randomBytes(16).toString('base64'),
        'Sec-WebSocket-Version': '13',
      },
    }, response => {
      response.resume()
      resolve(response.statusCode ?? 0)
    })
    handshake.once('upgrade', (response, socket) => {
      socket.destroy()
      resolve(response.statusCode ?? 0)
    })
    handshake.once('error', reject)
    handshake.setTimeout(5000, () => handshake.destroy(new Error('The test WebSocket did not respond.')))
    handshake.end()
  })
}

async function sendMessage(page: Page, text: string) {
  await page.getByLabel('Message', { exact: true }).fill(text)
  await page.getByRole('button', { name: 'Send message', exact: true }).click()
}

test('a signed-out visitor is redirected away from private member pages', async ({ page }) => {
  for (const path of ['/account', '/profile', '/preferences', '/search', '/chats', '/admin/review', '/admin/reports']) {
    await page.goto(path)
    await expect(page.getByRole('heading', { name: 'Sign in', exact: true })).toBeVisible()
    await expect(page).toHaveURL(/\/login$/)
  }
  await page.goto('/interests')
  await expect(page).toHaveURL(/\/login\?next=interests$/)
})

test('two members sign up, get approved, accept interest and chat in both directions', async ({ browser, baseURL }) => {
  const contexts = await Promise.all([1, 2, 3].map(() => browser.newContext({ baseURL })))
  const [first, second, admin] = await Promise.all(contexts.map(context => context.newPage()))
  for (const page of [first, second, admin]) page.setDefaultTimeout(10_000)
  const suffix = randomUUID().slice(0, 8)
  const firstName = 'Anu Browser ' + suffix
  const secondName = 'Dev Browser ' + suffix

  try {
    await test.step('Verify both email addresses and submit two profiles for review', async () => {
      await signup(first, 'first-' + suffix + '@example.test')
      await signup(second, 'second-' + suffix + '@example.test')
      await setupProfile(first, firstName, 'FEMALE')
      await setupProfile(second, secondName, 'MALE')
      await first.goto('/search')
      await expect(first.getByRole('heading', { name: 'Profile approval required' })).toBeVisible()
    })

    await test.step('Approve both photos and profiles through the admin queue', async () => {
      await approveMembers(admin, [firstName, secondName])
    })

    await test.step('Find the other profile and accept the interest from the recipient session', async () => {
      await first.goto('/search')
      await first.getByRole('link', { name: secondName, exact: true }).click()
      await first.getByRole('button', { name: 'Send interest' }).click()
      await expect(first.getByRole('status').filter({ hasText: 'Interest sent.' })).toBeVisible()
      const sent = await first.request.get('/api/interests/sent')
      expect(sent.ok()).toBe(true)
      const interests: { id: string; fullName: string }[] = await sent.json()
      const interestId = interests.find(interest => interest.fullName === secondName)?.id
      if (!interestId) throw new Error('The outgoing interest was missing from the sender’s list.')
      expect(await socketStatus(first, interestId)).toBe(403)
      await expect(first.getByRole('link', { name: 'Open chat' })).toHaveCount(0)
      await second.goto('/interests')
      const interestRow = second.getByRole('listitem').filter({
        has: second.getByRole('link', { name: firstName, exact: true }),
      })
      await interestRow.getByRole('button', { name: 'Accept', exact: true }).click()
      await interestRow.getByRole('link', { name: 'Open chat' }).click()
      await expect(second.getByText('Connected', { exact: true })).toBeVisible()
      await first.reload()
      await first.getByRole('link', { name: 'Open chat', exact: true }).click()
      await expect(first.getByText('Connected', { exact: true })).toBeVisible()
      expect(await socketStatus(first, interestId, false)).toBe(401)
      expect(await socketStatus(admin, interestId)).toBe(403)
    })

    await test.step('Exchange messages live, reject contact information and reload the history', async () => {
      const greeting = 'Hello, it is nice to meet you!'
      const reply = 'Nice to meet you too.'
      const privateContact = 'My email is test-contact@example.test'
      await sendMessage(first, greeting)
      await expect(second.getByRole('list', { name: 'Messages' }).getByText(greeting, { exact: true })).toBeVisible()
      await sendMessage(second, reply)
      await expect(first.getByRole('list', { name: 'Messages' }).getByText(reply, { exact: true })).toBeVisible()
      await sendMessage(first, privateContact)
      await expect(first.getByRole('alert').filter({ hasText: 'Remove phone numbers' })).toBeVisible()
      await expect(second.getByRole('list', { name: 'Messages' }).getByText(privateContact)).toHaveCount(0)
      await second.reload()
      await expect(second.getByRole('list', { name: 'Messages' }).getByText(greeting, { exact: true })).toBeVisible()
      await expect(second.getByRole('list', { name: 'Messages' }).getByText(reply, { exact: true })).toBeVisible()
      await expect(second.getByRole('list', { name: 'Messages' }).getByText(privateContact)).toHaveCount(0)
    })
  } finally {
    await Promise.all(contexts.map(context => context.close()))
  }
})
