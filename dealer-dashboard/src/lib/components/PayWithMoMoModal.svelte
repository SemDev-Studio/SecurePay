<script lang="ts">
  import { createEventDispatcher } from 'svelte';
  import Modal from '$lib/components/ui/Modal.svelte';
  import { apiClient } from '$lib/api/client';
  import { formatCurrency } from '$lib/utils/format';

  export let open = false;
  export let accountId = '';
  export let customerName = '';
  export let customerPhone = '';
  export let remainingBalance = 0; // pesewas

  const dispatch = createEventDispatcher();

  type Step = 'form' | 'otp' | 'processing' | 'success' | 'failed';
  let step: Step = 'form';
  let loading = false;
  let error = '';

  // form
  let amountGhs = '';
  let phone = '';
  let provider = 'mtn';
  let reference = '';
  let idempotencyKey = '';

  // otp
  let otp = '';

  // result
  let statusMessage = '';

  $: amountPesewas = Math.round(Number(amountGhs || 0) * 100);
  $: amountValid = amountPesewas > 0 && amountPesewas <= remainingBalance;

  function reset() {
    step = 'form'; loading = false; error = ''; otp = ''; reference = ''; statusMessage = ''; idempotencyKey = '';
  }

  function close() {
    reset();
    dispatch('close');
  }

  $: if (open && customerPhone && !phone) {
    phone = customerPhone.replace(/^\+233/, '0');
  }
  $: if (open && remainingBalance > 0 && !amountGhs) {
    amountGhs = ((remainingBalance > 0 ? Math.min(remainingBalance, 2000 * 100) : 0) / 100).toFixed(2);
  }

  async function initialize() {
    error = '';
    if (!amountValid) return error = 'Enter a valid amount up to the remaining balance.';
    if (!phone.trim()) return error = 'Enter the customer phone number.';

    loading = true;
    step = 'processing';
    idempotencyKey ||= crypto.randomUUID();
    try {
      const res = await apiClient('/api/paystack/initialize', {
        method: 'POST',
        headers: { 'Idempotency-Key': idempotencyKey },
        body: JSON.stringify({
          accountId,
          amount: Number(amountGhs),
          phone,
          provider,
          channel: 'mobile_money',
          idempotencyKey
        })
      });
      if (!res.ok) {
        const data = await res.json().catch(() => ({}));
        throw new Error(data.error || `Failed to initialize (${res.status})`);
      }
      const data = await res.json();
      reference = data.reference;
      statusMessage = data.displayText || 'Approve the payment prompt on your phone.';
      step = data.otpRequired ? 'otp' : 'processing';
      if (!data.otpRequired) {
        pollForSuccess();
      }
    } catch (e: any) {
      error = e.message || 'Failed to start payment';
      step = 'form';
    } finally {
      loading = false;
    }
  }

  async function submitOtp() {
    error = '';
    if (!/^\d{4,8}$/.test(otp)) return error = 'Enter the 4-8 digit OTP.';
    loading = true;
    try {
      const res = await apiClient('/api/paystack/otp', {
        method: 'POST',
        body: JSON.stringify({ reference, otp })
      });
      const data = await res.json().catch(() => ({}));
      if (!res.ok) throw new Error(data.error || 'OTP failed');
      if (data.status === 'success') {
        step = 'success';
        statusMessage = 'Payment successful — the device will unlock automatically.';
        dispatch('paid');
      } else if (data.otpRequired) {
        error = data.message || 'Another OTP is required.';
      } else {
        step = 'processing';
        pollForSuccess();
      }
    } catch (e: any) {
      error = e.message || 'OTP failed';
    } finally {
      loading = false;
    }
  }

  let pollTimer: ReturnType<typeof setTimeout> | null = null;
  function stopPolling() { if (pollTimer) { clearTimeout(pollTimer); pollTimer = null; } }

  async function pollForSuccess() {
    stopPolling();
    let attempts = 0;
    const tick = async () => {
      attempts++;
      try {
        const res = await apiClient(`/api/paystack/verify/${encodeURIComponent(reference)}`);
        const data = await res.json().catch(() => null);
        if (data?.status === 'success' || data?.applied) {
          step = 'success';
          statusMessage = 'Payment successful — the device will unlock automatically.';
          dispatch('paid');
          return;
        }
        if (data?.status === 'failed' || data?.status === 'abandoned') {
          step = 'failed';
          statusMessage = data.gatewayResponse || 'Payment failed or was abandoned.';
          return;
        }
      } catch { /* ignore */ }
      if (attempts < 20) {
        pollTimer = setTimeout(tick, 3000);
      } else {
        step = 'failed';
        statusMessage = 'Timed out waiting for payment confirmation. Use "Verify" later.';
      }
    };
    pollTimer = setTimeout(tick, 2500);
  }

  function done() {
    stopPolling();
    close();
  }
</script>

<Modal open={open} title="Pay with Mobile Money" on:close={close} size="md">
  {#if step === 'form'}
    <div class="space-y-4">
      <div class="min-w-0 rounded-lg border border-edge bg-surface-100 px-3 py-2.5 text-sm">
        <p class="text-xs text-ink-muted">Customer</p>
        <p class="truncate font-medium text-ink-primary" title={customerName}>{customerName}</p>
        <p class="mt-0.5 text-xs text-ink-muted">Remaining: <span class="num font-medium text-ink-primary">{formatCurrency(remainingBalance)}</span></p>
      </div>
      {#if error}
        <div class="alert-error !px-3 !py-2" role="alert">{error}</div>
      {/if}
      <div>
        <label class="label mb-1 block" for="pm-amount">Amount (GH₵)</label>
        <input id="pm-amount" type="number" inputmode="decimal" step="0.01" min="0.01" class="input" bind:value={amountGhs} placeholder="e.g. 5.00" />
        <div class="mt-1.5 flex flex-wrap gap-2">
          <button type="button" class="chip transition-colors hover:bg-hover" on:click={() => amountGhs = (remainingBalance / 100).toFixed(2)}>Pay full balance</button>
        </div>
      </div>
      <div>
        <label class="label mb-1 block" for="pm-phone">Mobile money number</label>
        <input id="pm-phone" type="tel" class="input" bind:value={phone} placeholder="055xxxxxxx" />
      </div>
      <div>
        <span class="label mb-1 block" id="pm-network-label">Network</span>
        <div class="grid grid-cols-3 gap-2" role="group" aria-labelledby="pm-network-label">
          {#each [
            { id: 'mtn', label: 'MTN MoMo' },
            { id: 'vod', label: 'Telecel' },
            { id: 'tgo', label: 'AirtelTigo' },
          ] as item, i}
            <button
              type="button"
              on:click={() => provider = item.id}
              aria-pressed={provider === item.id}
              class="min-w-0 truncate rounded-lg border px-2 py-2 text-xs font-medium transition sm:px-3
                     {provider === item.id ? 'border-emerald bg-emerald/10 text-emerald' : 'border-edge bg-surface-100 text-ink-secondary hover:bg-hover'}"
            >{item.label}</button>
          {/each}
        </div>
      </div>
    </div>
  {:else if step === 'processing'}
    <div class="flex flex-col items-center justify-center py-8 text-center">
      <div class="mb-3 h-10 w-10 animate-spin rounded-full border-2 border-emerald border-t-transparent"></div>
      <p class="text-sm font-medium text-ink-primary">Waiting for confirmation…</p>
      <p class="mt-1 max-w-xs break-words text-xs text-ink-muted">{statusMessage || 'Check the phone to approve the payment.'}</p>
      <p class="mt-3 max-w-full break-all font-mono text-[11px] text-ink-muted">Ref: {reference}</p>
    </div>
  {:else if step === 'otp'}
    <div class="space-y-4">
      {#if error}<div class="alert-error !px-3 !py-2" role="alert">{error}</div>{/if}
      <div class="alert-warning !px-3 !py-2">
        {statusMessage || 'Enter the OTP sent to the customer phone.'}
      </div>
      <div>
        <label class="label" for="pm-otp">OTP</label>
        <input id="pm-otp" type="text" inputmode="numeric" maxlength="8" class="input text-center text-lg tracking-[0.5em] font-mono" bind:value={otp} placeholder="••••" />
      </div>
      <p class="break-all font-mono text-[11px] text-ink-muted">Ref: {reference}</p>
    </div>
  {:else if step === 'success'}
    <div class="flex flex-col items-center justify-center py-6 text-center">
      <div class="mb-3 flex h-12 w-12 items-center justify-center rounded-full bg-emerald/10 text-emerald">
        <svg class="h-6 w-6" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.5"><path d="M5 13l4 4L19 7" stroke-linecap="round" stroke-linejoin="round"/></svg>
      </div>
      <p class="text-base font-semibold text-ink-primary">Payment confirmed</p>
      <p class="mt-1 max-w-xs break-words text-sm text-ink-muted">{statusMessage}</p>
    </div>
  {:else if step === 'failed'}
    <div class="flex flex-col items-center justify-center py-6 text-center">
      <div class="mb-3 flex h-12 w-12 items-center justify-center rounded-full bg-crimson/10 text-crimson">
        <svg class="h-6 w-6" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.5"><path d="M6 6l12 12M6 18L18 6" stroke-linecap="round"/></svg>
      </div>
      <p class="text-base font-semibold text-ink-primary">Payment not completed</p>
      <p class="mt-1 max-w-xs break-words text-sm text-ink-muted">{statusMessage}</p>
    </div>
  {/if}

  <svelte:fragment slot="footer">
    {#if step === 'form'}
      <button type="button" class="btn-outline" on:click={close} disabled={loading}>Cancel</button>
      <button type="button" class="btn-primary" on:click={initialize} disabled={loading || !amountValid}>
        {#if loading}<span class="h-4 w-4 animate-spin rounded-full border-2 border-white border-t-transparent" aria-hidden="true"></span>{/if}
        Request payment
      </button>
    {:else if step === 'otp'}
      <button type="button" class="btn-outline" on:click={() => { step = 'form'; error = ''; }}>Change</button>
      <button type="button" class="btn-primary" on:click={submitOtp} disabled={loading || !otp}>Submit OTP</button>
    {:else if step === 'processing'}
      <button type="button" class="btn-outline" on:click={() => { stopPolling(); step = 'form'; }}>Cancel</button>
      <button type="button" class="btn-primary" on:click={pollForSuccess}>Refresh status</button>
    {:else}
      <button type="button" class="btn-primary" on:click={done}>Done</button>
    {/if}
  </svelte:fragment>
</Modal>
