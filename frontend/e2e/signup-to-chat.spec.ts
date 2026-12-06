import { createHmac, randomBytes, randomUUID } from 'node:crypto'
import { request as handshakeRequest } from 'node:http'
import { readFile } from 'node:fs/promises'
import { expect, test } from '@playwright/test'
import type { APIRequestContext, Page } from '@playwright/test'

const mail = process.env.MATRIMONY_E2E_MAIL_URL
const adminKey = process.env.MATRIMONY_E2E_ADMIN_SECRET
const firstPhoto = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAGAAAABgCAIAAABt+uBvAAAAsklEQVR4nO3QAQ2DAAAEMVShAg0TiQyc4GIy/hKaVEGP33mlvM+dcsxHBAkSJChkPiJIkCBBIYIECRIkSJAgQYIi5iOCBAkSFCJIkCBBggQJEiQoYj4iSJAgQSGCBAkSJEiQIEGCIuYjggQJEhQiSJAgQYIECRIkKGI+IkiQIEEhggQJEiRIkCBBgiLmI4IECRIUIkiQIEGCBAkSJChiPiJIkCBBIYIECRIkSJAgQV8N+gORfd1nTiRvfAAAAABJRU5ErkJggg==', 'base64')
const secondPhoto = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAGAAAABgCAIAAABt+uBvAAAApElEQVR4nO3QQQ0AIBDAsPONF3QhBwd82aPJBCyds7YezfeDeIAAAQIEKBwgQIAAAQoHCBAgQIDCAQIECBCgcIAAAQIEKBwgQIAAAQoHCBAgQIDCAQIECBCgcIAAAQIEKBwgQIAAAQoHCBAgQIDCAQIECBCgcIAAAQIEKBwgQIAAAQoHCBAgQIDCAQIECBCgcIAAAQIEKBwgQIAAAQoHCBAgQD+7SdfoDACSt7IAAAAASUVORK5CYII=', 'base64')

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

async function activatePlus(page: Page) {
  await page.goto('/plans')
  const plus = page.getByRole('region', { name: 'Plus', exact: true })
  await plus.getByRole('button', { name: 'Start test checkout' }).click()
  await page.getByRole('button', { name: 'Simulate successful payment' }).click()
  await expect(plus.getByText(/Plus active until/)).toBeVisible()
}

async function signup(page: Page, email: string, phone?: string) {
  await page.goto('/signup')
  await page.getByLabel('Email address').fill(email)
  await page.getByRole('checkbox', { name: /accept the data-use notice/i }).check()
  await page.getByRole('checkbox', { name: /here to seek marriage/i }).check()
  await page.getByRole('button', { name: 'Send signup code' }).click()
  const code = await newestCode(page.request, email, 'Your Matrimony verification code')
  await page.getByRole('textbox', { name: 'Verification code', exact: true }).fill(code)
  await page.getByRole('button', { name: 'Verify email', exact: true }).click()
  await expect(page).toHaveURL(/\/profile$/)
  expect((await page.request.get('/api/profiles/me')).status()).toBe(404)
  if (!phone) {
    await page.goto('/account')
    return
  }
  await page.goto('/verification')
  await expect(page.getByRole('heading', { name: 'Account verification', exact: true })).toBeVisible()
  await page.getByLabel('Indian mobile number').fill(phone)
  await page.getByRole('button', { name: 'Send phone code', exact: true }).click()
  const phoneCode = await newestCode(page.request, email, 'Matrimony demo phone verification code')
  await page.getByLabel('Phone verification code').fill(phoneCode)
  await page.getByRole('button', { name: 'Verify phone', exact: true }).click()
  await expect(page.getByRole('status').filter({ hasText: 'Demo phone verified.' })).toBeVisible()
  await page.getByRole('link', { name: 'Continue to your account' }).click()
  await expect(page).toHaveURL(/\/account$/)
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
  await page.getByLabel('Choose photo').setInputFiles({ name: 'test.png', mimeType: 'image/png', buffer: gender === 'FEMALE' ? firstPhoto : secondPhoto })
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
  await expect(page.getByText(/Your profile is live/)).toBeVisible()
}

async function approveMemberPhotos(admin: Page, names: string[]) {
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
    const approvePhoto = photoRow.getByRole('button', { name: 'Approve', exact: true })
    await expect(approvePhoto).toBeDisabled()
    await photoRow.getByRole('checkbox', { name: /I checked for one clear face/ }).check()
    await approvePhoto.click()
    await expect(photoRow).toHaveCount(0)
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

test('the landing page gives visitors a signup path on a small screen', async ({ page }) => {
  await page.setViewportSize({ width: 320, height: 800 })
  await page.goto('/')
  await expect(page.getByRole('heading', { name: 'Find someone worth meeting.' })).toBeVisible()
  await expect.poll(() => page.getByRole('img', { name: /bride and groom/ })
    .evaluate(element => (element as HTMLImageElement).naturalWidth)).toBeGreaterThan(0)
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(320)
  await page.getByRole('link', { name: 'Create your profile' }).click()
  await expect(page.getByRole('heading', { name: 'Create your account' })).toBeVisible()
})

test('a signed-out visitor is redirected away from private member pages', async ({ page }) => {
  for (const path of ['/account', '/profile', '/preferences', '/search', '/matching', '/plans', '/chats', '/admin/review', '/admin/reports']) {
    await page.goto(path)
    await expect(page.getByRole('heading', { name: 'Sign in', exact: true })).toBeVisible()
    await expect(page).toHaveURL(/\/login$/)
  }
  await page.goto('/interests')
  await expect(page).toHaveURL(/\/login\?next=interests$/)
})

test('an Indian mobile signup uses only one Mailpit code and signs in again', async ({ page }) => {
  const mobile = '+91 87654 12309'
  await page.goto('/signup')
  await page.getByRole('radio', { name: 'Continue with mobile' }).check()
  await expect(page.getByLabel('Email address')).toHaveCount(0)
  await expect(page.locator('.auth-mobile-input').getByText('+91', { exact: true })).toBeVisible()
  const field = page.getByRole('textbox', { name: 'Indian mobile number' })
  await field.fill(mobile)
  await expect(field).toHaveValue('8765412309')
  await page.getByRole('checkbox', { name: /accept the data-use notice/i }).check()
  await page.getByRole('checkbox', { name: /here to seek marriage/i }).check()
  await page.getByRole('button', { name: 'Send signup code' }).click()
  await expect(page.getByText(/local Mailpit/)).toBeVisible()
  const signupCode = await newestCode(page.request, 'mobile-auth@example.test', 'Your Matrimony demo mobile signup code')
  await page.getByRole('textbox', { name: 'Verification code', exact: true }).fill(signupCode)
  await page.getByRole('button', { name: 'Verify mobile', exact: true }).click()
  await expect(page).toHaveURL(/\/profile$/)
  const signupSession = await (await page.request.get('/api/auth/session')).json()
  expect(signupSession.role).toBe('MEMBER')
  expect(signupSession.phoneVerificationRequired).toBe(false)
  await page.getByRole('button', { name: 'Sign out', exact: true }).click()
  await expect(page).toHaveURL(/\/login$/)
  await page.getByRole('radio', { name: 'Continue with mobile' }).check()
  await page.getByRole('textbox', { name: 'Indian mobile number' }).fill(mobile)
  await page.getByRole('button', { name: 'Send login code' }).click()
  const loginCode = await newestCode(page.request, 'mobile-auth@example.test', 'Your Matrimony demo mobile login code')
  await page.getByRole('textbox', { name: 'Login code', exact: true }).fill(loginCode)
  await page.getByRole('button', { name: 'Verify and sign in' }).click()
  await expect(page).toHaveURL(/\/account$/)
  const loginSession = await (await page.request.get('/api/auth/session')).json()
  expect(loginSession.accountId).toBe(signupSession.accountId)
})

test('two members sign up, match, chat, share contact and call safely', async ({ browser, baseURL }) => {
  const contexts = await Promise.all([1, 2, 3].map(() => browser.newContext({ baseURL })))
  const [first, second, admin] = await Promise.all(contexts.map(context => context.newPage()))
  for (const page of [first, second, admin]) page.setDefaultTimeout(10_000)
  const suffix = randomUUID().slice(0, 8)
  const firstName = 'Anu Browser ' + suffix
  const secondName = 'Dev Browser ' + suffix

  try {
    await test.step('Verify both email addresses and publish two profiles', async () => {
      await signup(first, 'first-' + suffix + '@example.test', '+918765410000')
      await signup(second, 'second-' + suffix + '@example.test', '+918765410001')
      await setupProfile(first, firstName, 'FEMALE')
      await setupProfile(second, secondName, 'MALE')
      await first.goto('/search')
      await expect(first.getByRole('heading', { name: 'Search profiles' })).toBeVisible()
      await expect(first.getByRole('link', { name: secondName, exact: true })).toBeVisible()
    })

    await test.step('Review both private photos through the admin queue', async () => {
      await approveMemberPhotos(admin, [firstName, secondName])
    })

    await test.step('Save matching settings and compare both views', async () => {
      for (const [page, star, pada] of [[first, '1', '1'], [second, '3', '2']] as const) {
        await page.goto('/matching')
        await page.getByLabel('Birth star (nakshatra)').selectOption(star)
        await page.getByLabel('Pada', { exact: true }).selectOption(pada)
        await page.getByLabel('Share my profile visits').check()
        await page.getByRole('button', { name: 'Save matching settings' }).click()
        await expect(page.getByRole('status').filter({ hasText: 'Matching settings saved.' })).toBeVisible()
      }
      await first.goto('/search?city=Chennai')
      await first.getByLabel('Search name').fill('Chennai members')
      await first.getByRole('button', { name: 'Save search', exact: true }).click()
      await expect(first.getByRole('status').filter({ hasText: 'Search saved.' })).toBeVisible()
      await first.getByRole('link', { name: secondName, exact: true }).click()
      await first.getByRole('button', { name: 'Shortlist', exact: true }).click()
      await expect(first.getByRole('button', { name: 'Remove from shortlist' })).toBeVisible()

      const score = '100% mutual match'
      await expect(first.getByText(score, { exact: true })).toBeVisible()
      await first.getByText('See all ten checks').click()
      await expect(first.getByText('Rajju', { exact: true })).toBeVisible()
      const firstPorutham = await first.getByRole('region', { name: 'Horoscope matching (porutham)' }).textContent()

      await second.setViewportSize({ width: 390, height: 844 })
      await second.goto('/matching')
      await second.getByRole('region', { name: 'Who viewed me' })
        .getByRole('link', { name: firstName, exact: true }).click()
      await expect(second.getByText(score, { exact: true })).toBeVisible()
      await second.getByText('See all ten checks').click()
      await expect(second.getByRole('region', { name: 'Horoscope matching (porutham)' })).toHaveText(firstPorutham ?? '')

      expect(await second.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(390)
      await second.setViewportSize({ width: 1280, height: 720 })

      await first.goto('/matching')
      await expect(first.getByRole('region', { name: 'Shortlist' })
        .getByRole('link', { name: secondName, exact: true })).toBeVisible()
      await first.getByRole('link', { name: 'Chennai members' }).click()
      await expect(first).toHaveURL(/search\?city=Chennai$/)
      await expect(first.getByLabel('City', { exact: true })).toHaveValue('Chennai')
    })

    await test.step('Keep results visible and make filters and account options reachable on a phone', async () => {
      await first.setViewportSize({ width: 390, height: 844 })
      await first.goto('/search')
      await expect(first.getByRole('link', { name: secondName, exact: true })).toBeVisible()
      const filters = first.getByRole('button', { name: 'Filters', exact: true })
      await expect(filters).toHaveAttribute('aria-expanded', 'false')
      await expect(first.getByLabel('City', { exact: true })).toBeHidden()
      await filters.click()
      await expect(first.getByLabel('City', { exact: true })).toBeVisible()
      await first.getByRole('button', { name: 'Hide filters', exact: true }).click()
      await expect(first.getByLabel('City', { exact: true })).toBeHidden()
      await first.locator('summary').filter({ hasText: 'Account' }).click()
      await expect(first.getByRole('navigation', { name: 'Account settings' })
        .getByRole('link', { name: 'Plans and billing' })).toBeVisible()
      expect(await first.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(390)
      await first.setViewportSize({ width: 1280, height: 720 })
    })

    await test.step('Pay for Plus, download a sample GST invoice and revoke export access on refund', async () => {
      await first.setViewportSize({ width: 390, height: 844 })
      await first.goto('/plans')
      const plus = first.getByRole('region', { name: 'Plus', exact: true })
      await expect(plus.getByRole('link', { name: 'Download shortlist CSV' })).toHaveCount(0)
      await first.getByLabel('Place of supply (sample invoice)').selectOption('KARNATAKA')
      await plus.getByRole('button', { name: 'Start test checkout' }).click()
      await first.getByRole('button', { name: 'Simulate successful payment' }).click()
      await expect(plus.getByText(/Plus active until/)).toBeVisible()
      const [csv] = await Promise.all([
        first.waitForEvent('download'),
        plus.getByRole('link', { name: 'Download shortlist CSV' }).click(),
      ])
      expect(await readFile(await csv.path(), 'utf8')).toContain(secondName)
      const [invoice] = await Promise.all([
        first.waitForEvent('download'),
        first.getByRole('link', { name: 'Download GST invoice' }).click(),
      ])
      expect(await readFile(await invoice.path(), 'utf8')).toContain('IGST (18%)')
      await first.getByRole('button', { name: 'Request test refund' }).click()
      await first.getByRole('button', { name: 'Confirm test refund' }).click()
      await expect(first.getByText('Refunded', { exact: true })).toBeVisible()
      await expect(first.getByRole('link', { name: 'Download credit note' })).toBeVisible()
      await expect(plus.getByRole('link', { name: 'Download shortlist CSV' })).toHaveCount(0)
      expect((await first.request.get('/api/billing/shortlist.csv')).status()).toBe(403)
      expect(await first.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(390)
      await first.setViewportSize({ width: 1280, height: 720 })
    })

    await test.step('Keep free discovery and interests available while Plus access is locked', async () => {
      await first.goto('/search')
      const row = first.getByRole('listitem').filter({ has: first.getByRole('link', { name: secondName, exact: true }) })
      await expect(row.getByText('Photo reviewed', { exact: true })).toBeVisible()
      await expect(row.getByRole('img')).toHaveCount(0)
      await row.getByRole('link', { name: secondName, exact: true }).click()
      await expect(first.getByRole('link', { name: 'View photo with Plus' })).toBeVisible()
      await expect(first.getByRole('button', { name: 'Send interest' })).toBeEnabled()
      await activatePlus(first)
    })

    await test.step('Find the other profile and accept the interest from the recipient session', async () => {
      await first.goto('/search')
      const avatar = first.getByRole('img', { name: 'Blurred profile photo of ' + secondName, exact: true })
      await expect(avatar).toBeVisible()
      await expect.poll(() => avatar.evaluate(image => (image as HTMLImageElement).naturalWidth)).toBeGreaterThan(0)
      await first.getByRole('link', { name: secondName, exact: true }).click()
      await expect(avatar).toBeVisible()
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
      await expect(second.getByRole('heading', { name: 'Chat and calls are part of Plus' })).toBeVisible()
      await expect(second.getByRole('link', { name: 'See Plus plans' })).toBeVisible()
      expect(await socketStatus(second, interestId)).toBe(403)
      await first.reload()
      await first.getByRole('link', { name: 'Open chat', exact: true }).click()
      await expect(first.getByRole('heading', { name: 'Chat and calls are part of Plus' })).toBeVisible()
      await activatePlus(second)
      await second.goto('/chats/' + interestId)
      await first.getByRole('button', { name: 'Check again' }).click()
      await expect(second.getByText('Connected', { exact: true })).toBeVisible()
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
    await test.step('Require both members to agree before revealing either verified number', async () => {
      for (const [page, name] of [[first, secondName], [second, firstName]] as const) {
        await page.goto('/search')
        const row = page.getByRole('listitem').filter({ has: page.getByRole('link', { name, exact: true }) })
        await expect(row.getByText('Demo phone check', { exact: true })).toBeVisible()
        await expect(row.getByText('Photo reviewed', { exact: true })).toBeVisible()
        await row.getByRole('link', { name, exact: true }).click()
        await expect(page.getByRole('region', { name: 'Share phone numbers' })).toBeVisible()
      }

      const firstPanel = first.getByRole('region', { name: 'Share phone numbers' })
      const secondPanel = second.getByRole('region', { name: 'Share phone numbers' })
      const reveal = 'Reveal phone number'
      const agree = 'Agree to share my verified phone'
      await firstPanel.getByRole('button', { name: agree }).click()
      await expect(firstPanel.getByText('Waiting for the other member to agree.')).toBeVisible()
      await expect(firstPanel.getByRole('button', { name: reveal })).toHaveCount(0)
      await expect(secondPanel.getByRole('button', { name: reveal })).toHaveCount(0)
      await secondPanel.getByRole('button', { name: agree }).click()

      await second.setViewportSize({ width: 390, height: 844 })
      await secondPanel.getByRole('button', { name: reveal }).click()
      const firstNumber = secondPanel.getByRole('link', { name: '+918765410000', exact: true })
      await expect(firstNumber).toHaveAttribute('href', 'tel:+918765410000')
      expect(await second.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(390)

      await firstPanel.getByRole('button', { name: 'Refresh sharing status' }).click()
      await firstPanel.getByRole('button', { name: reveal }).click()
      await expect(firstPanel.getByRole('link', { name: '+918765410001', exact: true })).toBeVisible()
      await firstPanel.getByRole('button', { name: 'Stop sharing' }).click()
      await expect(firstPanel.getByText('You stopped sharing with this member.')).toBeVisible()
      await expect(secondPanel.getByText('Waiting for the other member to agree.')).toBeVisible({ timeout: 12_000 })
      await expect(firstNumber).toHaveCount(0)
      await expect(secondPanel.getByRole('button', { name: reveal })).toHaveCount(0)

      const firstEmailPanel = first.getByRole('region', { name: 'Share email addresses' })
      const secondEmailPanel = second.getByRole('region', { name: 'Share email addresses' })
      await firstEmailPanel.getByRole('button', { name: 'Agree to share my verified email' }).click()
      await expect(firstEmailPanel.getByRole('button', { name: 'Reveal email address' })).toHaveCount(0)
      await secondEmailPanel.getByRole('button', { name: 'Agree to share my verified email' }).click()
      await secondEmailPanel.getByRole('button', { name: 'Reveal email address' }).click()
      await expect(secondEmailPanel.locator('a[href^="mailto:"]')).toBeVisible()
      await firstEmailPanel.getByRole('button', { name: 'Stop sharing' }).click()
      await expect(secondEmailPanel.locator('a[href^="mailto:"]')).toHaveCount(0, { timeout: 12_000 })
    })
    await test.step('Connect voice and video, revoke Plus during an active call, then verify call safety', async () => {
      await first.getByRole('link', { name: 'Open chat', exact: true }).click()
      await second.getByRole('link', { name: 'Open chat', exact: true }).click()
      const chatId = new URL(first.url()).pathname.split('/').at(-1)
      if (!chatId) throw new Error('The accepted chat was unavailable.')
      const firstCall = first.getByRole('region', { name: 'Calls', exact: true })
      const secondCall = second.getByRole('region', { name: 'Calls', exact: true })
      await firstCall.getByRole('button', { name: 'Voice call', exact: true }).click()
      await expect(secondCall.getByText('Incoming voice call', { exact: true })).toBeVisible()
      await expect(secondCall.locator('audio')).toHaveCount(0)
      await secondCall.getByRole('button', { name: 'Decline call' }).click()
      await expect(firstCall.getByText('Call declined.', { exact: true })).toBeVisible()

      await firstCall.getByRole('button', { name: 'Voice call', exact: true }).click()
      await secondCall.getByRole('button', { name: 'Accept call' }).click()
      for (const panel of [firstCall, secondCall]) {
        await expect(panel.getByText('Voice call connected', { exact: true })).toBeVisible()
        await expect.poll(() => panel.locator('audio').evaluate(element => {
          const stream = (element as HTMLAudioElement).srcObject as MediaStream | null
          return stream?.getAudioTracks().filter(track => track.readyState === 'live').length ?? 0
        })).toBe(1)
      }
      await firstCall.getByRole('button', { name: 'Mute microphone' }).click()
      await expect(firstCall.getByRole('button', { name: 'Unmute microphone' })).toBeVisible()
      await firstCall.getByRole('button', { name: 'End call', exact: true }).click()
      await expect(secondCall.getByText('Call ended.', { exact: true })).toBeVisible()
      await expect(secondCall.locator('audio, video')).toHaveCount(0)

      await secondCall.getByRole('button', { name: 'Video call', exact: true }).click()
      await expect(firstCall.getByText('Incoming video call', { exact: true })).toBeVisible()
      await firstCall.getByRole('button', { name: 'Accept call' }).click()
      for (const panel of [firstCall, secondCall]) {
        await expect(panel.getByText('Video call connected', { exact: true })).toBeVisible()
        await expect.poll(() => panel.getByLabel('Other member’s video').evaluate(
          element => (element as HTMLVideoElement).videoWidth)).toBeGreaterThan(0)
      }
      await secondCall.getByRole('button', { name: 'Turn camera off' }).click()
      await expect(secondCall.getByRole('button', { name: 'Turn camera on' })).toBeVisible()
      expect(await second.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(390)

      const billingTab = await first.context().newPage()
      await billingTab.goto('/plans')
      await billingTab.getByRole('button', { name: 'Request test refund' }).click()
      await billingTab.getByRole('button', { name: 'Confirm test refund' }).click()
      await expect(billingTab.getByRole('region', { name: 'Plus', exact: true })
        .getByRole('link', { name: 'Download shortlist CSV' })).toHaveCount(0)
      await billingTab.close()
      for (const page of [first, second]) {
        await expect(page.getByRole('heading', { name: 'Chat and calls are part of Plus' })).toBeVisible()
        await expect(page.locator('audio, video')).toHaveCount(0)
      }
      expect(await socketStatus(second, chatId)).toBe(403)

      await activatePlus(first)
      await first.goto('/chats/' + chatId)
      await second.getByRole('button', { name: 'Check again' }).click()
      await expect(first.getByText('Connected', { exact: true })).toBeVisible()
      await expect(second.getByText('Connected', { exact: true })).toBeVisible()
      await secondCall.getByRole('button', { name: 'Voice call', exact: true }).click()
      await firstCall.getByRole('button', { name: 'Accept call' }).click()
      await expect(firstCall.getByText('Voice call connected', { exact: true })).toBeVisible()

      await firstCall.getByRole('button', { name: 'Report during call' }).click()
      const report = first.getByRole('dialog')
      await report.getByLabel('Reason').selectOption('INAPPROPRIATE_CONTENT')
      await report.getByLabel('Details (optional)').fill('Automated call safety test')
      await report.getByRole('button', { name: 'Send report' }).click()
      await expect(firstCall.getByText('Report sent for admin review.')).toBeVisible()
      const reports = await admin.request.get('/api/admin/reports')
      expect(reports.ok()).toBe(true)
      expect((await reports.json()).some((entry: { reason: string }) => entry.reason === 'INAPPROPRIATE_CONTENT')).toBe(true)

      await firstCall.getByRole('button', { name: 'Block during call' }).click()
      await first.getByRole('dialog').getByRole('button', { name: 'Confirm block' }).click()
      await expect(first).toHaveURL(/\/chats$/)
      await expect(second.getByRole('heading', { name: 'Chat unavailable' })).toBeVisible()
      await expect(second.locator('audio, video')).toHaveCount(0)
      expect(await socketStatus(second, chatId)).toBe(403)
      expect((await second.request.get('/api/chats/' + chatId + '/call-config')).status()).toBe(404)
    })
  } finally {
    await Promise.all(contexts.map(context => context.close()))
  }
})

test('a member completes a demo ID check, downloads data and erases the account', async ({ page }) => {
  await signup(page, 'trust-' + randomUUID().slice(0, 8) + '@example.test')
  await page.getByRole('link', { name: 'Manage account verification' }).click()
  const start = page.getByRole('button', { name: 'Run demo identity check' })
  await expect(start).toBeDisabled()
  await page.getByRole('checkbox', { name: /I consent to this identity check/i }).check()
  await start.click()
  await expect(page.getByText('Status · Demo completed', { exact: true })).toBeVisible()
  await page.getByRole('link', { name: 'Continue to your account' }).click()
  const downloadPromise = page.waitForEvent('download')
  await page.getByRole('link', { name: 'Download my data' }).click()
  expect((await downloadPromise).suggestedFilename()).toBe('matrimony-data.zip')
  await page.getByRole('button', { name: 'Delete account', exact: true }).click()
  await page.getByLabel('Type DELETE to confirm').fill('DELETE')
  await page.getByRole('button', { name: 'Permanently delete', exact: true }).click()
  await expect(page).toHaveURL(/\/login\?account=deleted$/)
  expect((await page.request.get('/api/account/me/export')).status()).toBe(401)
})
