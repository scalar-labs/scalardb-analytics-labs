import { type ClassValue, clsx } from "clsx";
import { twMerge } from "tailwind-merge";

export function cn(...inputs: ClassValue[]): string {
  return twMerge(clsx(inputs));
}

/** The part of a Semantic Catalog URN after its domain, such as `dataset:shop.public.orders`. */
export function shortUrn(urn: string | null | undefined): string {
  if (!urn) return "";
  const parts = urn.split(":");
  return parts.length > 5 ? parts.slice(5).join(":") : urn;
}

/** An element URN as its name, such as `shop.public.orders.id`; other text as it is. */
function elementName(text: string): string {
  return text.startsWith("urn:scalardb:analytics:")
    ? text
        .split(":")
        .slice(5)
        .join(":")
        .replace(/^[a-z-]+:/, "")
    : text;
}

function shorten(value: unknown): unknown {
  if (typeof value === "string") return elementName(value);
  if (Array.isArray(value)) return value.map(shorten);
  if (typeof value === "object" && value !== null) {
    return Object.fromEntries(Object.entries(value).map(([key, inner]) => [key, shorten(inner)]));
  }
  return value;
}

/**
 * A fact value as text: strings as they are, a list or a one-member object of a list as its
 * items, and anything else as indented JSON, with element URNs shown by name.
 */
export function valueText(value: unknown): string {
  if (value === null || value === undefined) return "";
  const shown = shorten(value);
  if (typeof shown === "string") return shown;
  if (Array.isArray(shown) && shown.every((item) => typeof item !== "object"))
    return shown.join(", ");
  if (typeof shown === "object" && shown !== null) {
    const entries = Object.entries(shown);
    const [only] = entries;
    if (
      entries.length === 1 &&
      only &&
      Array.isArray(only[1]) &&
      only[1].every((item) => typeof item !== "object")
    ) {
      return `${only[0]}: ${only[1].join(", ")}`;
    }
  }
  return JSON.stringify(shown, null, 2);
}

/** An element's name for the reader: a correspondence's two ends joined with ⇔. */
export function elementLabel(urn: string): string {
  const name = shortUrn(urn).replace(/^[a-z-]+:/, "");
  return name.includes(",") ? name.split(",").join("  ⇔  ") : name;
}

/** The domain a Semantic Catalog URN belongs to, such as `sales`. */
export function domainOf(urn: string | null | undefined): string | null {
  const parts = (urn ?? "").split(":");
  return parts[0] === "urn" && parts.length > 4 ? (parts[3] ?? null) : null;
}

/** The last segment of a filesystem path. */
export function lastSegment(path: string): string {
  return path.split(/[\\/]/).filter(Boolean).at(-1) ?? path;
}
