"use client";

import { useEffect, useId, useRef, type PropsWithChildren } from "react";
import { Button } from "./button";
import { CloseIcon } from "./icons";

type DialogProps = PropsWithChildren<{
  open: boolean;
  onClose: () => void;
  title: string;
  description?: string;
  kind?: "modal" | "drawer";
}>;

export function Dialog({ open, onClose, title, description, kind = "modal", children }: DialogProps) {
  const ref = useRef<HTMLDialogElement>(null);
  const titleId = useId();
  const descriptionId = useId();

  useEffect(() => {
    const dialog = ref.current;
    if (!dialog) return;
    if (open && !dialog.open) dialog.showModal();
    if (!open && dialog.open) dialog.close();
  }, [open]);

  return (
    <dialog
      ref={ref}
      className={`h29-dialog h29-dialog--${kind}`}
      aria-labelledby={titleId}
      aria-describedby={description ? descriptionId : undefined}
      onCancel={(event) => {
        event.preventDefault();
        onClose();
      }}
      onClose={onClose}
    >
      <div className="h29-dialog__header">
        <div>
          <h2 id={titleId}>{title}</h2>
          {description && <p id={descriptionId}>{description}</p>}
        </div>
        <Button variant="ghost" size="sm" aria-label="Kapat" onClick={onClose} autoFocus>
          <CloseIcon />
        </Button>
      </div>
      <div className="h29-dialog__body">{children}</div>
    </dialog>
  );
}

export function Modal(props: Omit<DialogProps, "kind">) {
  return <Dialog {...props} kind="modal" />;
}

export function Drawer(props: Omit<DialogProps, "kind">) {
  return <Dialog {...props} kind="drawer" />;
}
