import { useId, type InputHTMLAttributes } from "react";

export type TextInputProps = InputHTMLAttributes<HTMLInputElement> & {
  label: string;
  hint?: string;
  error?: string;
};

export function TextInput({ label, hint, error, id, className = "", ...props }: TextInputProps) {
  const generatedId = useId();
  const inputId = id ?? generatedId;
  const helpId = `${inputId}-help`;
  return (
    <label className={`h29-field ${className}`.trim()} htmlFor={inputId}>
      <span className="h29-field__label">{label}</span>
      <input
        id={inputId}
        className="h29-input"
        aria-invalid={error ? "true" : undefined}
        aria-describedby={hint || error ? helpId : undefined}
        {...props}
      />
      {(hint || error) && <span id={helpId} className={error ? "h29-field__error" : "h29-field__hint"}>{error ?? hint}</span>}
    </label>
  );
}
