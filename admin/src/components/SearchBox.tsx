import { useEffect, useRef, useState } from 'react'
import { searchToSend } from '../lib/search'
import { Icon } from './Icon'

/** Search input that reports its value after a short pause (or on Enter). */
export function SearchBox({
  value,
  onSearch,
  placeholder = 'Search',
  delay = 350,
}: {
  value: string
  onSearch: (q: string) => void
  placeholder?: string
  delay?: number
}) {
  const [text, setText] = useState(value)
  const [lastValue, setLastValue] = useState(value)
  if (value !== lastValue) {
    // The URL changed underneath us (back button, "clear filters"): adopt it, unless it is just the trimmed form
    // of what is typed (adopting that would eat a space typed before the pause: "office chai" -> "officechai").
    setLastValue(value)
    if (searchToSend(text, value) !== null) setText(value)
  }
  // Callers pass inline callbacks; keep the latest one without re-arming the timer on every parent render.
  const onSearchRef = useRef(onSearch)
  useEffect(() => {
    onSearchRef.current = onSearch
  })
  const pending = searchToSend(text, value)
  useEffect(() => {
    if (pending === null) return
    const t = window.setTimeout(() => onSearchRef.current(pending), delay)
    return () => window.clearTimeout(t)
  }, [pending, delay])
  return (
    <div className="search">
      <Icon name="search" size={16} />
      <input
        type="search"
        value={text}
        placeholder={placeholder}
        aria-label={placeholder}
        onChange={(e) => setText(e.target.value)}
        onKeyDown={(e) => {
          if (e.key === 'Enter' && pending !== null) onSearchRef.current(pending)
        }}
      />
    </div>
  )
}
