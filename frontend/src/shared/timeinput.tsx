import { pad } from './format';

// <input type="time"> and "datetime-local" follow the browser's locale, which shows AM/PM for e.g. en-US. The app is
// Polish and wants 24-hour time everywhere, so the time part is two selects (hour 00–23, minute 00–59).

const HOURS = Array.from({ length: 24 }, (_, i) => pad(i));
const MINUTES = Array.from({ length: 60 }, (_, i) => pad(i));

interface TimeProps { value: string; onChange: (hhmm: string) => void; disabled?: boolean; label?: string }

/** value and result are 'HH:MM' */
export function TimeInput24({ value, onChange, disabled, label }: TimeProps) {
  const [h = '00', m = '00'] = (value || '00:00').split(':');
  return (
    <span class="time24" role="group" aria-label={label}>
      <select value={h} disabled={disabled} aria-label="HH" onChange={e => onChange(`${e.currentTarget.value}:${m}`)}>
        {HOURS.map(x => <option key={x} value={x}>{x}</option>)}
      </select>
      <b>:</b>
      <select value={m} disabled={disabled} aria-label="MM" onChange={e => onChange(`${h}:${e.currentTarget.value}`)}>
        {MINUTES.map(x => <option key={x} value={x}>{x}</option>)}
      </select>
    </span>
  );
}

interface DateTimeProps { value: string; onChange: (local: string) => void; title?: string }

/** value and result are 'YYYY-MM-DDTHH:MM' (what datetime-local used); empty value shows a blank date and 00:00 */
export function DateTimeInput24({ value, onChange, title }: DateTimeProps) {
  const date = value.slice(0, 10), time = value.slice(11, 16) || '12:00';
  return (
    <span class="datetime24" title={title}>
      <input type="date" value={date} onChange={e => e.currentTarget.value && onChange(`${e.currentTarget.value}T${time}`)} />
      <TimeInput24 value={time} onChange={tm => date && onChange(`${date}T${tm}`)} />
    </span>
  );
}
