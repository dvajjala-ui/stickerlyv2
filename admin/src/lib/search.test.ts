import { describe, expect, it } from 'vitest'
import { searchToSend } from './search'

describe('searchToSend (W6)', () => {
  it('sends the trimmed text when it differs from the current search', () => {
    expect(searchToSend('office', '')).toBe('office')
    expect(searchToSend('  office chai ', 'office')).toBe('office chai')
    expect(searchToSend('', 'office')).toBe('')
  })

  it('sends nothing for a trailing space, so the box keeps it and paging is not reset', () => {
    expect(searchToSend('office ', 'office')).toBeNull()
    expect(searchToSend('office', 'office')).toBeNull()
    expect(searchToSend('   ', '')).toBeNull()
  })
})
