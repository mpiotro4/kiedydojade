import { useState } from 'preact/hooks';

// The contact address, kept away from bots: it is put together only after a click, so it is neither in the
// page nor written out whole in the code.
export function Email({ label }: { label: string }) {
  const [shown, setShown] = useState(false);
  if (!shown) return <button type="button" class="email-show" onClick={() => setShown(true)}>{label}</button>;
  const address = ['mpiotro4', ['outlook', 'com'].join('.')].join(String.fromCharCode(64));
  return <a href={`mailto:${address}`}>{address}</a>;
}
