import type { FormItemProps } from "antd";

/** Same rule as the backend (common Patterns.MOBILE) and the app: 11 digits starting with 199 or 197. */
export const MOBILE = /^(199|197)\d{8}$/;

const STARTS = ["199", "197"];

/**
 * Form.Item props for a mobile number field: only digits are kept (pasted spaces and dashes drop out), a wrong start
 * is flagged while typing, and a short number once the field is left (or on save).
 */
export function mobileItem(message: string, prefixMessage: string, required: boolean): Partial<FormItemProps> {
  return {
    normalize: (v?: string) => (v ?? "").replace(/\D/g, "").slice(0, 11),
    validateTrigger: ["onChange", "onBlur"],
    rules: [
      { required, message, validateTrigger: ["onChange", "onBlur"] },
      {
        validateTrigger: ["onChange", "onBlur"],
        validator: (_, v?: string) =>
          !v || STARTS.some((s) => v.startsWith(s) || s.startsWith(v)) ? Promise.resolve() : Promise.reject(new Error(prefixMessage)),
      },
      { pattern: MOBILE, message, validateTrigger: "onBlur" },
    ],
  };
}
