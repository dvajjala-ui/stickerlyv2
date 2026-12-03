import { describe, expect, it } from 'vitest'
import { linkErrorMessage, withoutLinkError } from './linkError'

const HASH = '#error=access_denied&error_code=otp_expired&error_description=Email+link+is+invalid+or+has+expired'

describe('sign-in link errors (F5)', () => {
  it('reads the message from the hash or the query', () => {
    expect(linkErrorMessage(HASH, '')).toBe("That sign-in link didn't work (Email link is invalid or has expired). Request a new one below.")
    expect(linkErrorMessage('', '?error_description=Nope')).toMatch(/\(Nope\)/)
    expect(linkErrorMessage('', '')).toBeNull()
  })

  it('strips the error parameters once read, keeping anything else', () => {
    expect(withoutLinkError(HASH, '')).toEqual({ hash: '', search: '' })
    expect(withoutLinkError('', '?status=draft&error=x&error_description=Nope')).toEqual({ hash: '', search: '?status=draft' })
    expect(withoutLinkError('#keep=1', '?error_code=otp_expired')).toEqual({ hash: '#keep=1', search: '' })
  })

  it('leaves a clean location alone, so the sign-in screen never loops', () => {
    expect(withoutLinkError('', '')).toBeNull()
    expect(withoutLinkError('#keep=1', '?status=draft')).toBeNull()
  })
})
