# Models and sources: what was decided, and why

Decided on 23 Dec 2026. What other companies allow was read on their own pages that day ([G1] and so on, list at the
end), unless another date is given. Our own numbers were counted on the live database. How each key is made and what
may be sent where: [AI_SERVICES_SETUP.md](AI_SERVICES_SETUP.md).

## Which model does which job

| Job | Model | When it cannot answer | Free limit, price | Why this one |
| --- | --- | --- | --- | --- |
| Read a picture | Groq `qwen/qwen3.8-27b` | The picture waits for the next run | 10 requests a minute, 100 a day, 8,000 tokens a minute, 200,000 a day [G1] | Groq's only picture model for general use [G2]. A preview, so it may go away [G3] |
| Search words, film, second look at safety | Gemini `gemini-flash-lite-latest` | Cloudflare `llama-3.2-11b-vision-instruct` | Gemini: free, numbers not published [A3]; paid $0.30 in, $2.50 out per million tokens [A1]. Cloudflare: 10,000 neurons a day [C1] | The name follows Google's newest small model. The model 3.1 Flash-Lite itself ends 7 May 2027 [A2][A4] |
| Captions | GPT `gpt-6.2-sol`, on the server | Groq `openai/gpt-oss-120b`, after 2 hours | The owner's ChatGPT plan. Plus: 17 to 180 Sol messages in 5 hours [O1] | The sharpest lines in the test of 10 Dec ([GPT_EDITOR.md](GPT_EDITOR.md)) |
| Pack names | Groq `openai/gpt-oss-20b` | The pack keeps its working name | 10 requests a minute, 100 a day, 200,000 tokens a day [G1] | Meant for live use [G3] |
| Safety of a caption | Groq `openai/gpt-oss-safeguard-20b` | The sticker waits | 3 requests a minute, 100 a day, 2,000 tokens a minute [G1] | Judges by our own rules. A preview [G3] |
| Judge of the finished sticker | Gemini `gemini-flash-lite-latest`, no key yet | New stickers wait (with `enforce`) | Free; paid about $0.44 per 1,000 [A1] | `gemini-2.5-flash-lite` is only for earlier users [A4] and gave us an error 404. `gemini-3.5-flash-lite` was not tried |
| Captions that are almost the same | Gemini `gemini-embedding-001` | The sticker goes out without this check | Free [A1], numbers not published. Ends 14 May 2028 [A2] | Another model means doing every caption again |
| Cut-outs | `rembg` with `isnet-general-use`, on GitHub's computer | The picture gets a caption instead | Free. The code is Apache-2.0; the licence of the model file was not checked [R1] | Makes stickers, not memes |
| Drawing | Cloudflare `flux-2-klein-4b`, off | Nothing is drawn | About 110 neurons a drawing. Gemini draws only for money [A1] | Better sources and the judge come first |

No paid service is needed for any of this.

- **Groq reads about 46 pictures a day, whatever `vision_per_day` says.** The tokens per day end it (23 Dec: 198,761 of
  200,000 used), and they come back evenly over 24 hours. Groq counts about 2,048 tokens for each picture on top of
  what an answer reports, so a request with two pictures costs about 8,700. Read from 17 to 22 Dec: 34 to 52 a day.
- **A caption waits until its safety check has answered.** Before this rule, 10 of the 148 live stickers with our words
  had gone out unchecked.
- **Weak stickers are mostly pictures used as found.** GPT's nightly review called 66 live ones weak. 64 of them were
  such pictures, with tiny or long text, several panels or a subject far away. So `sticker_fit` also looks at how
  small the letters are.

**Gemini's free terms: the owner decides, still open** [A5]. The service may not be used in an app "directed toward, or
likely to be accessed by" people under 18. What is sent free may train models and be read by people, and nothing
personal may be sent. Apps offered in the EEA, the UK or Switzerland must pay. Our 18+ gate covers one lane only, and
collected pictures show real people. Rely on it, pay, or move these jobs somewhere else? This is not legal advice.

## Sources

| Source | Decision | Pictures by 23 Dec | Rights and credit |
| --- | --- | --- | --- |
| Uploads | More of them, and first in the queue | not counted | Published as sent, with the person's made-up name. Can be reported and taken down |
| Pinterest, through HandNavigate | Keep, the main source (owner, 3 Dec) | 1,391 in, 512 used | Pinterest's rules forbid it [P1] and the owner accepts that. Credit and takedown are a must |
| Imgflip, empty templates | Keep. We write the joke, in Hinglish | 50 in, 38 used | Each picture belongs to its owner [I1]. Their list needs no key [I2]. Credit as found |
| Wikimedia clips | Keep, not more | 6 in, none used | A licence for each file. Name maker and licence; some licences also bind the changed file [W1] |
| Photos from Openverse and Wikimedia | Off (`harvest.stock`) | 68 in, 40 used; 41 in, 25 used | A free licence for each picture. But 41 of 47 such stickers were no stickers |
| Flickr | No | none | Commercial use needs a commercial key [F1]. Openverse has its free photos |
| Reddit | No | none | Closed to new apps (read 2 Dec). Collecting anyway means getting round that |
| Imgur | No | none | The factory's own search uses only sources that allow it. Without a key it does nothing |
| Sticker.ly | Only to learn how packs are built | none | Nothing of it goes into the catalogue |

The settings still name Flickr, Reddit and Imgur ([status/factory.md](status/factory.md)). They bring nothing.

- Never get round a block or a limit, and one account per service. On Pinterest only a person signs in, never a program.
- Waiting pictures are not deleted. The best are read first.
- **Before changing a filter,** count the rejected pictures by reason (`last_error`), site and topic. Put back only
  those whose rule has changed since, never one that a safety rule or a takedown refused.
- **Switch a topic off** when fewer than a quarter of at least 30 finished pictures were used.
- **Better topics help more than looser filters.** By 23 Dec 617 pictures were used and 712 refused: 196 were no
  stickers, 181 had too general a topic, 140 were copies, 65 showed animals, 40 real or protected people, 37 had a low
  score, 12 were private photos of children.
- **More pictures do not help.** 1,172 were waiting on 25 Dec, for 46 readings a day.
- **An actor is never the idea or the name of a pack.** Indian courts protect a person's face, voice and catchphrases,
  not a film's title. So a sticker's film details name the film and never the actor.

## Open, in this order
1. **The same 30 pictures through Groq, Gemini and Cloudflare:** Hinglish, Hindi letters, a child, a real person. Then
   we know who may read when Groq is used up. No safety flag may be missed.
2. **A second reader for those days,** or the short check that is built and off (`metadata.confirm`). Both need the
   owner's answer about Gemini's terms.
3. **Three pictures in one request, not tried.** Set the repository variable `GROQ_VISION_TPM` to 9000. If Groq finds
   the request too large (413), the factory goes back to two. Estimate: 52 pictures a day instead of 46. Compare the
   readings of the same pictures at two and at three before keeping it.
4. **The owner looks at Groq's own limits page.** If it says 100 requests a day for each model, `text_per_day` of 400
   can never be reached.
5. **The judge:** the owner grades 20 good and 20 bad stickers and makes its key. First `sticker_judge` = `record`, and
   `enforce` when it agrees with the owner in 80 of 100.
6. **Cut-outs:** `recipes.cutout_default` on, when the owner finds at least 3 in 5 samples good.
7. **20 pictures drawn again.** Switch it on when the owner keeps 15 of them.
8. A new sticker keeps 20 tags and the first reading's come first, so Gemini's search words can fall off the end.

## Read on 23 Dec 2026, unless a date is given
- [G1](https://console.groq.com/docs/rate-limits) [G2](https://console.groq.com/docs/vision)
  [G3](https://console.groq.com/docs/models)
- [A1](https://aistudio.google.com/docs/pricing) [A2](https://aistudio.google.com/docs/deprecations)
  [A3](https://aistudio.google.com/docs/rate-limits) [A4](https://aistudio.google.com/docs/models)
  [A5](https://aistudio.google.com/docs/terms)
- [C1](https://developers.cloudflare.com/workers-ai/platform/pricing/) · [O1](https://learn.chatgpt.com/docs/pricing) ·
  [R1](https://github.com/xuebinqin/DIS)
- [I1](https://imgflip.com/terms) [I2](https://imgflip.com/api) [F1](https://www.flickr.com/services/api/tos/)
  [W1](https://commons.wikimedia.org/wiki/Commons:Reusing_content_outside_Wikimedia)
- [P1](https://policy.pinterest.com/en/developer-guidelines) (2 Dec). More about each source:
  [research/sourcing-and-selection.md](research/sourcing-and-selection.md)
