import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import { ChipsInput, EmojiInput } from './ChipsInput'
import { Field, Segmented } from './ui'

const none = () => {}

describe('Field', () => {
  it.each([
    ['tags', <ChipsInput key="tags" label="Tags" value={['chai']} onChange={none} />],
    ['emojis', <EmojiInput key="emojis" value={['😂']} onChange={none} />],
    ['a switch', <Segmented key="switch" label="Rating" value="adult" options={[{ value: 'general', label: 'General' }, { value: 'adult', label: '18+' }]} onChange={none} />],
  ])('does not pass a click on its title to a button of %s', (_, control) => {
    const html = renderToStaticMarkup(<Field label="Title">{control}</Field>)
    expect(html).not.toContain('<label')
    expect(html).toContain('role="group" aria-label="Title"')
  })

  it('labels a single input, so a click on its title goes there', () => {
    expect(renderToStaticMarkup(<Field label="Caption"><input /></Field>)).toMatch(/^<label.*Caption.*<input/)
  })
})
