// The parts of the AI SDK's chat types that the AI Elements components read. The agent pane does
// not use the AI SDK, so they are declared here instead of depending on the `ai` package.

export type ChatStatus = "submitted" | "streaming" | "ready" | "error";

/** A message as AI Elements reads it: its role and its text parts. */
export type UIMessage = {
  id: string;
  role: "system" | "user" | "assistant";
  parts: ({ type: "text"; text: string } | { type: string; text?: never })[];
};

/** A file attached to a prompt. */
export type FileUIPart = { type: "file"; mediaType: string; filename?: string; url: string };

/** A document attached to a prompt as a source. */
export type SourceDocumentUIPart = {
  type: "source-document";
  sourceId: string;
  mediaType: string;
  title: string;
  filename?: string;
};
