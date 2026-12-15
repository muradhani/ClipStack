// Cloudflare Worker that keeps the Gemini API key off the device.
// The app POSTs {"mime": "audio/wav", "audio": "<base64>"} and receives the
// transcript as a JSON array: [{"text": "...", "start_ms": 0, "end_ms": 1500}].
//
// Secret: GEMINI_API_KEY (wrangler secret put GEMINI_API_KEY)

const MODEL = "gemini-flash-latest";
const MAX_AUDIO_BASE64_CHARS = 20 * 1024 * 1024;

const SYSTEM_INSTRUCTION =
  "You are a professional transcriber. Transcribe the audio exactly as spoken into a JSON array. " +
  "Detect the language automatically (e.g. Arabic, English). " +
  "If Arabic, maintain the dialect (Ammiya). " +
  "Each segment should be 3-7 words. Output ONLY the JSON array.";

const PROMPT = `Transcribe the audio provided.
Detect the spoken language(s) automatically and transcribe in the language
actually spoken. Do not translate. If the speaker switches languages,
keep each part in its original language.

Expected JSON format (timestamps in milliseconds from the start of the audio):
[
  {"text": "first few words", "start_ms": 0, "end_ms": 1500},
  {"text": "next few words", "start_ms": 1500, "end_ms": 3000}
]

Transcribe EVERY word spoken. Do not skip any part of the audio.
If there is no speech, return an empty array: [].`;

export default {
  async fetch(request, env) {
    if (request.method !== "POST") {
      return new Response("Method not allowed", { status: 405 });
    }

    let body;
    try {
      body = await request.json();
    } catch {
      return new Response("Invalid JSON", { status: 400 });
    }
    if (body.mime !== "audio/wav" || typeof body.audio !== "string" || body.audio.length === 0) {
      return new Response("Expected audio/wav payload", { status: 400 });
    }
    if (body.audio.length > MAX_AUDIO_BASE64_CHARS) {
      return new Response("Audio too large", { status: 413 });
    }

    const upstream = await fetch(
      `https://generativelanguage.googleapis.com/v1beta/models/${MODEL}:generateContent`,
      {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          "x-goog-api-key": env.GEMINI_API_KEY,
        },
        body: JSON.stringify({
          systemInstruction: { parts: [{ text: SYSTEM_INSTRUCTION }] },
          contents: [
            {
              parts: [
                { inlineData: { mimeType: "audio/wav", data: body.audio } },
                { text: PROMPT },
              ],
            },
          ],
          generationConfig: { responseMimeType: "application/json", temperature: 0.1 },
        }),
      },
    );

    if (!upstream.ok) {
      return new Response("Upstream error", { status: 502 });
    }
    const result = await upstream.json();
    const text = result?.candidates?.[0]?.content?.parts?.[0]?.text;
    if (typeof text !== "string") {
      return new Response("No transcript returned", { status: 502 });
    }
    return new Response(text, { headers: { "Content-Type": "application/json" } });
  },
};
