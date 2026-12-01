"use client";

import { useState, useEffect, useRef, type ChangeEvent, type KeyboardEvent } from "react";
import styles from "./AdminSearch.module.css";

export interface AdminSearchProps {
  placeholder?: string;
}

/**
 * Admin global search.
 *
 * D-22: The backend endpoint (GET /admin/search) does not exist yet.
 * The component shows an "awaiting backend" state without firing
 * doomed requests per keystroke. Once the backend implements
 * GET /api/v1/admin/search, uncomment the api call and wire it up.
 */
export function AdminSearch({ placeholder = "Search…" }: AdminSearchProps) {
  const [value, setValue] = useState("");
  const [open, setOpen] = useState(false);
  const wrapRef = useRef<HTMLDivElement>(null);
  const inputRef = useRef<HTMLInputElement>(null);

  useEffect(() => {
    if (!open) return;
    const onPointerDown = (e: MouseEvent) => {
      if (wrapRef.current && !wrapRef.current.contains(e.target as Node)) {
        setOpen(false);
      }
    };
    document.addEventListener("mousedown", onPointerDown);
    return () => document.removeEventListener("mousedown", onPointerDown);
  }, [open]);

  const handleChange = (e: ChangeEvent<HTMLInputElement>) => {
    const next = e.target.value;
    setValue(next);
    setOpen(true);
    if (next.trim().length < 2) {
      setOpen(false);
    }
  };

  const handleKeyDown = (e: KeyboardEvent<HTMLInputElement>) => {
    if (e.key === "Escape") {
      e.preventDefault();
      setOpen(false);
      return;
    }
  };

  return (
    <div className={styles.wrapper} ref={wrapRef}>
      <div className={styles.box}>
        <svg
          width="16"
          height="16"
          viewBox="0 0 24 24"
          fill="none"
          stroke="currentColor"
          strokeWidth="2"
          strokeLinecap="round"
          strokeLinejoin="round"
          aria-hidden="true"
        >
          <circle cx="11" cy="11" r="8" />
          <line x1="21" y1="21" x2="16.65" y2="16.65" />
        </svg>
        <input
          ref={inputRef}
          type="search"
          className={styles.input}
          value={value}
          onChange={handleChange}
          onKeyDown={handleKeyDown}
          onFocus={() => setOpen(true)}
          placeholder={placeholder}
          aria-label="Global search"
        />
      </div>

      {open && value.trim().length >= 2 && (
        <div className={styles.panel} role="region" aria-label="Search results">
          <p className={styles.status}>
            Global search is awaiting a backend endpoint. Once{" "}
            <code>GET /admin/search</code> is available, results will appear
            here.
          </p>
        </div>
      )}
    </div>
  );
}
