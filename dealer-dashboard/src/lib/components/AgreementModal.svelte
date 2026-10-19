<script lang="ts">
  /**
   * Signed Device Financing Agreement reader. Shows the exact text stored at
   * enrolment (falls back to a regenerated copy client-side), the captured
   * signature, and prints a clean document via the browser.
   */
  import type { Customer } from '$lib/types';
  import { buildAgreement, agreementToday } from '$lib/utils/agreement';

  export let open = false;
  export let customer: Customer;
  export let signatureDataUrl: string | null = null; // fresh signature right after enrolment
  export let onClose: () => void = () => {};

  $: date = customer?.consentAt
    ? new Date(customer.consentAt < 1_000_000_000_000 ? customer.consentAt * 1000 : customer.consentAt)
        .toLocaleDateString('en-GB', { day: '2-digit', month: '2-digit', year: 'numeric' })
    : agreementToday();

  $: regenerated = !customer?.agreementText?.trim();
  $: agreementText = customer?.agreementText?.trim()
    ? customer.agreementText
    : buildAgreement({
        surname: customer?.surname ?? '',
        idType: customer?.idType ?? '',
        idNumber: customer?.nationalId ?? '',
        phone: customer?.phoneNumber ?? '',
        otherPhone: customer?.otherPhone ?? '',
        dateOfBirth: customer?.dateOfBirth ?? '',
        gender: customer?.gender ?? '',
        maritalStatus: customer?.maritalStatus ?? '',
        employmentStatus: customer?.employmentStatus ?? '',
        region: customer?.region ?? '',
        district: customer?.district ?? '',
        physicalAddress: customer?.physicalAddress ?? '',
        preferredLanguage: customer?.preferredLanguage ?? '',
        customerName: customer?.customerName ?? '',
        deviceModel: customer?.deviceModel ?? '',
        imei: customer?.imei ?? '',
        planName: customer?.planName ?? '',
        totalLoanAmountCents: customer?.totalLoanAmount ?? 0,
        downPaymentCents: customer?.downPayment ?? 0,
        dailyRateCents: customer?.dailyRate ?? 0,
        termDays: customer?.termDays ?? 0,
        kinName: customer?.nextOfKinName ?? '',
        kinRelation: customer?.nextOfKinRelation ?? '',
        kinPhone: customer?.nextOfKinPhone ?? '',
        refereeName: customer?.refereeName ?? '',
        refereePhone: customer?.refereePhone ?? '',
        guarantorName: customer?.guarantorName ?? '',
        guarantorRelation: customer?.guarantorRelation ?? '',
        guarantorPhone: customer?.guarantorPhone ?? '',
        guarantorId: customer?.guarantorIdNumber ?? ''
      }, date);

  $: signatureSrc = signatureDataUrl
    || (customer?.customerSignaturePath ? `/api/accounts/${customer.id}/photos/signature` : null);

  function printAgreement() {
    const win = window.open('', '_blank', 'width=820,height=1000');
    if (!win) return;
    const escaped = agreementText
      .replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
    win.document.write(`<!doctype html><html><head><title>Touch Base — Device Financing Agreement</title>
      <style>body{font-family:ui-sans-serif,system-ui,sans-serif;color:#111;padding:32px;max-width:760px;margin:auto;}
      pre{white-space:pre-wrap;font-size:13px;line-height:1.55;font-family:inherit;}
      img{display:block;margin:12px 0;border:1px solid #ccc;padding:8px;max-width:340px;background:#fff;}</style>
      </head><body><pre>${escaped}</pre>` +
      (signatureSrc ? `<h4>Customer signature — ${date}</h4><img src="${signatureSrc}" alt="signature" />` : '') +
      `</body></html>`);
    win.document.close();
    win.focus();
    win.print();
  }
</script>

{#if open}
  <div
    class="fixed inset-0 z-[70] flex flex-col bg-surface-200"
    role="dialog"
    aria-modal="true"
    aria-labelledby="agreement-title"
  >
    <div class="flex shrink-0 items-center gap-2 border-b border-edge px-3 py-2.5 sm:gap-3 sm:px-4 sm:py-3">
      <button type="button" class="btn-ghost btn-sm shrink-0" on:click={onClose}>
        <svg class="h-4 w-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" aria-hidden="true">
          <path d="M15 18l-6-6 6-6" stroke-linecap="round" stroke-linejoin="round" />
        </svg>
        Close
      </button>
      <div class="min-w-0 flex-1">
        <p id="agreement-title" class="truncate text-sm font-bold text-ink-primary" title="Device Financing Agreement — {customer?.customerName ?? ''}">
          <span class="hidden sm:inline">Device Financing Agreement — </span>{customer?.customerName ?? ''}
        </p>
        <p class="truncate text-2xs text-ink-muted">
          Signed {date}{#if regenerated} · regenerated from account data{/if}
        </p>
      </div>
      <button type="button" class="btn-outline btn-sm shrink-0" on:click={printAgreement}>
        <svg class="h-3.5 w-3.5" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" aria-hidden="true">
          <path d="M6 9V3h12v6M6 18H4a1 1 0 01-1-1v-6a2 2 0 012-2h14a2 2 0 012 2v6a1 1 0 01-1 1h-2M6 14h12v7H6z" stroke-linecap="round" stroke-linejoin="round" />
        </svg>
        <span class="hidden min-[400px]:inline">Print / save PDF</span>
        <span class="min-[400px]:hidden">Print</span>
      </button>
    </div>
    <div class="min-h-0 flex-1 overflow-y-auto overscroll-contain">
      <pre class="mx-auto max-w-3xl whitespace-pre-wrap break-words px-4 py-5 font-sans text-sm leading-relaxed text-ink-primary sm:px-6">{agreementText}</pre>
      {#if signatureSrc}
        <div class="mx-auto max-w-3xl px-4 pb-8 pb-safe sm:px-6">
          <p class="text-2xs font-bold uppercase tracking-wide text-ink-muted">Customer signature — {date}</p>
          <img src={signatureSrc} alt="Customer signature" class="mt-2 max-h-40 max-w-full rounded border border-edge bg-white p-2" />
        </div>
      {/if}
    </div>
  </div>
{/if}
