import { useState } from 'react'
import type { FormEvent } from 'react'
import { checkResponse, csrfHeaders } from './auth'
import { ErrorPanel } from './DiscoveryError'
import { errorText, useDiscovery } from './useDiscovery'
import './BillingPage.css'

type Mode = 'DISABLED' | 'DEMO' | 'RAZORPAY_TEST'
type OrderState = 'PENDING' | 'FAILED' | 'EXPIRED' | 'PAID' | 'REFUND_PENDING' | 'REFUND_FAILED' | 'REFUNDED'

interface Order {
  id: string
  provider: Mode
  state: OrderState
  totalPaise: number
  createdAt: string
  paidAt: string | null
  accessUntil: string | null
  refundedAt: string | null
  checkoutUrl: string | null
  checkoutExpired: boolean
}

interface Billing {
  mode: Mode
  checkoutAvailable: boolean
  plusActive: boolean
  plusUntil: string | null
  subtotalPaise: number
  taxPaise: number
  planDays: number
  orders: Order[]
}

const base = '/api/billing'
const price = new Intl.NumberFormat('en-IN', { style: 'currency', currency: 'INR' })
const date = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium' })
const states: Record<OrderState, string> = {
  PENDING: 'Awaiting payment', FAILED: 'Payment failed', EXPIRED: 'Checkout expired', PAID: 'Paid',
  REFUND_PENDING: 'Refund processing', REFUND_FAILED: 'Refund failed', REFUNDED: 'Refunded',
}

function money(amount: number) {
  return price.format(amount / 100)
}

function orderLink(order: Order) {
  return base + '/orders/' + order.id
}

export function BillingPage() {
  const { result, retry } = useDiscovery<Billing>(base)
  const [busy, setBusy] = useState(false)
  const [notice, setNotice] = useState('')
  const [error, setError] = useState('')
  const [confirmRefund, setConfirmRefund] = useState<string | null>(null)

  async function act(path: string, body?: object) {
    setBusy(true)
    setNotice('')
    setError('')
    try {
      const headers = await csrfHeaders()
      if (body) headers.set('Content-Type', 'application/json')
      const response = await fetch(path, { method: 'POST', headers, body: body && JSON.stringify(body) })
      await checkResponse(response)
      const order: Order = await response.json()
      setNotice(order.state === 'PAID' && path.endsWith('/test-payment')
        ? 'Test payment confirmed. Your Plus access is active.'
        : order.state === 'REFUNDED' ? 'Test refund completed. Plus access from this payment has ended.'
          : states[order.state] + '.')
      setConfirmRefund(null)
      retry()
    } catch (failure) {
      setError(errorText(failure))
    } finally {
      setBusy(false)
    }
  }

  function purchase(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    void act(base + '/orders', { placeOfSupply: new FormData(event.currentTarget).get('placeOfSupply') })
  }

  if (result.state === 'loading') return <><h1 id="page-title">Plans and billing</h1><p role="status">Loading plans…</p></>
  if (result.state === 'error') return <><h1 id="page-title">Plans and billing</h1><ErrorPanel error={result.error} retry={retry} /></>
  const billing = result.data
  const pending = billing.orders.find(order => order.state === 'PENDING' && order.provider === billing.mode)
  const pendingPath = pending && orderLink(pending)
  const expiry = billing.plusUntil

  return <>
    <h1 id="page-title">Plans and billing</h1>
    {billing.mode !== 'DISABLED' && <p className="billing-test">
      {billing.mode === 'DEMO' ? 'Local test checkout' : 'Razorpay Test Mode'} · Payments, GST documents, and refunds here are for testing.
    </p>}
    {notice && <p role="status" className="billing-notice">{notice}</p>}
    {error && <p role="alert" className="error">{error}</p>}

    <div className="billing-plans">
      <section className="discovery-panel billing-plan" aria-labelledby="free-plan">
        <h2 id="free-plan">Free</h2>
        <p className="billing-price">₹0</p>
        <p>Browse profiles, search and match, save a shortlist, and send and accept interests.</p>
        {!billing.plusActive && <p className="billing-plan-status">Current plan</p>}
        <a href="/matching">Go to Matching</a>
      </section>
      <section className="discovery-panel billing-plan billing-plus" aria-labelledby="plus-plan">
        <h2 id="plus-plan">Plus</h2>
        <p className="billing-price">{money(billing.subtotalPaise + billing.taxPaise)} <span>for {billing.planDays} days</span></p>
        <p>{money(billing.subtotalPaise)} + {money(billing.taxPaise)} sample GST · One-time payment</p>
        <ul>
          <li>View reviewed member photos.</li>
          <li>Reveal verified contact details when both members agree.</li>
          <li>Message and call accepted matches when both have Plus.</li>
          <li>Download your shortlist as a CSV.</li>
        </ul>
        {billing.plusActive ? <>
          <p className="billing-plan-status">Plus active{expiry ? ' until ' + date.format(new Date(expiry)) : ''}</p>
          <a href={base + '/shortlist.csv'} download="shortlist.csv" className="primary-link">Download shortlist CSV</a>
        </> : !billing.checkoutAvailable ? <p>Test checkout is currently unavailable.</p>
          : pending ? <a href="#billing-checkout">Continue your checkout</a>
            : <form className="billing-form" onSubmit={purchase}>
              <label htmlFor="billing-supply">Place of supply (sample invoice)</label>
              <select id="billing-supply" name="placeOfSupply" defaultValue="TAMIL_NADU">
                <option value="TAMIL_NADU">Tamil Nadu</option>
                <option value="KARNATAKA">Karnataka</option>
              </select>
              <button type="submit" disabled={busy}>Start test checkout</button>
            </form>}
      </section>
    </div>

    {pending && pendingPath && <section className="discovery-panel billing-section" id="billing-checkout" aria-labelledby="billing-checkout-title">
      <h2 id="billing-checkout-title">Test checkout</h2>
      <p>{money(pending.totalPaise)} · Plus for {billing.planDays} days</p>
      {pending.provider === 'DEMO' ? <div className="discovery-actions">
        {pending.checkoutExpired
          ? <button type="button" disabled={busy} onClick={() => void act(pendingPath + '/refresh')}>Clear expired checkout</button>
          : <>
            <button type="button" disabled={busy} onClick={() => void act(pendingPath + '/test-payment', { success: true })}>
              Simulate successful payment
            </button>
            <button type="button" className="secondary-button" disabled={busy}
              onClick={() => void act(pendingPath + '/test-payment', { success: false })}>Simulate failed payment</button>
          </>}
      </div> : <div className="discovery-actions">
        {pending.checkoutUrl ? <>
          <a className="primary-link" href={pending.checkoutUrl} target="_blank" rel="noopener noreferrer">Open Razorpay test checkout</a>
          <button type="button" className="secondary-button" disabled={busy}
            onClick={() => void act(pendingPath + '/refresh')}>Check payment</button>
        </> : <button type="button" disabled={busy}
          onClick={() => void act(pendingPath + '/checkout')}>Prepare Razorpay test checkout</button>}
      </div>}
    </section>}

    <section className="discovery-panel billing-section" aria-labelledby="billing-history">
      <h2 id="billing-history">Billing history</h2>
      {billing.orders.length === 0 ? <p>Your invoices and refunds will appear here.</p>
        : <ul className="billing-history">{billing.orders.map(order => {
          const path = orderLink(order)
          const hosted = order.provider === 'RAZORPAY_TEST'
          return <li key={order.id}>
            <div className="billing-row">
              <div><strong>Plus · {money(order.totalPaise)}</strong>
                <p>{date.format(new Date(order.createdAt))} · {order.provider === 'DEMO' ? 'Local test' : 'Razorpay test'}</p></div>
              <span className="billing-order-state" data-state={order.state}>{states[order.state]}</span>
            </div>
            <div className="discovery-actions">
              {order.paidAt && <a href={path + '/invoice'} download>Download GST invoice</a>}
              {order.refundedAt && <a href={path + '/credit-note'} download>Download credit note</a>}
              {hosted && order.paidAt && !order.refundedAt && <button type="button" className="secondary-button"
                disabled={busy} onClick={() => void act(path + '/refresh')}>Check refund status</button>}
              {['PAID', 'REFUND_FAILED'].includes(order.state) && confirmRefund !== order.id &&
                <button type="button" className="secondary-button" disabled={busy}
                  onClick={() => setConfirmRefund(order.id)}>Request test refund</button>}
            </div>
            {confirmRefund === order.id && <div className="billing-refund">
              <p>Refund {money(order.totalPaise)} and end Plus access from this payment when the refund completes?</p>
              <div className="discovery-actions">
                <button type="button" disabled={busy} onClick={() => void act(path + '/refund')}>Confirm test refund</button>
                <button type="button" className="secondary-button" disabled={busy} onClick={() => setConfirmRefund(null)}>Cancel</button>
              </div>
            </div>}
          </li>
        })}</ul>}
    </section>
  </>
}
