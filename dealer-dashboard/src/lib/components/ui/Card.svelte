<script lang="ts">
  export let hover: boolean = true;
</script>

<div class="card w-full min-w-0 p-4 sm:p-5 {hover ? 'card-hover' : ''} {$$props.class ?? ''}">
  <slot />
</div>
