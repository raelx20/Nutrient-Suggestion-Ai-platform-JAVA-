"use client";

import { useEffect, useState } from "react";
import { AdminPageHeader } from "@/components/admin";
import { Button } from "@/components/common";
import { counsellorsApi } from "@/lib/api";
import type { CounsellorResponse } from "@/types";
import styles from "../admin-pages.module.css";

export default function AdminCounsellorsPage() {
  const [counsellors, setCounsellors] = useState<CounsellorResponse[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [newCounsellor, setNewCounsellor] = useState<{
    userId: string;
    specialty: string;
    qualification: string;
    phone: string;
    active: boolean;
  }>({
    userId: "",
    specialty: "",
    qualification: "",
    phone: "",
    active: true,
  });
  const [creating, setCreating] = useState(false);

  useEffect(() => {
    counsellorsApi
      .list()
      .then((data) => {
        setCounsellors(data.content);
        setLoading(false);
      })
      .catch(() => {
        setError("Failed to load counsellors.");
        setLoading(false);
      });
  }, []);

  const handleCreate = async (e: React.FormEvent) => {
    e.preventDefault();
    setCreating(true);
    try {
      await counsellorsApi.create(newCounsellor);
      setNewCounsellor({ userId: "", specialty: "", qualification: "", phone: "", active: true });
      const refreshed = await counsellorsApi.list();
      setCounsellors(refreshed.content);
    } catch {
      setError("Failed to create counsellor.");
    } finally {
      setCreating(false);
    }
  };

  const handleDeactivate = async (id: string) => {
    if (!window.confirm("Deactivate this counsellor?")) {
      return;
    }
    try {
      await counsellorsApi.deactivate(id);
      setCounsellors((prev) => prev.map((c) => (c.id === id ? { ...c, active: false } : c)));
    } catch {
      setError("Failed to deactivate counsellor.");
    }
  };

  if (loading) {
    return (
      <div className={styles.page}>
        <AdminPageHeader title="Counsellors" description="Loading counsellors…" />
      </div>
    );
  }

  if (error) {
    return (
      <div className={styles.page}>
        <AdminPageHeader title="Counsellors" description="Manage nutrition counsellors." />
        <div className={styles.error ?? "error"}>{error}</div>
      </div>
    );
  }

  return (
    <div className={styles.page}>
      <AdminPageHeader
        title="Counsellors"
        description="Manage nutrition counsellors: availability, contact, and referral volume."
      />

      <form onSubmit={handleCreate} className={styles.form ?? "form"}>
        <h2 className={styles.heading ?? "heading"}>Register a counsellor</h2>
        <div className={styles.fieldRow ?? "fieldRow"}>
          <input
            name="userId"
            placeholder="User ID (linked account)"
            value={newCounsellor.userId}
            onChange={(e) => setNewCounsellor({ ...newCounsellor, userId: e.target.value })}
            required
          />
          <input
            name="specialty"
            placeholder="Specialty (e.g. Diabetes)"
            value={newCounsellor.specialty}
            onChange={(e) => setNewCounsellor({ ...newCounsellor, specialty: e.target.value })}
            required
          />
          <input
            name="qualification"
            placeholder="Qualification (e.g. RD, CDN)"
            value={newCounsellor.qualification}
            onChange={(e) => setNewCounsellor({ ...newCounsellor, qualification: e.target.value })}
          />
          <input
            name="phone"
            placeholder="Phone"
            value={newCounsellor.phone}
            onChange={(e) => setNewCounsellor({ ...newCounsellor, phone: e.target.value })}
          />
          <label className={styles.checkboxLabel ?? "checkboxLabel"}>
            <input
              type="checkbox"
              checked={newCounsellor.active}
              onChange={(e) =>
                setNewCounsellor({ ...newCounsellor, active: e.target.checked })
              }
            />
            Active
          </label>
          <Button type="submit" disabled={creating}>
            {creating ? "Creating…" : "Add counsellor"}
          </Button>
        </div>
      </form>

      <h2 className={styles.heading ?? "heading"}>Counsellor directory</h2>
      <div className={styles.tableWrapper ?? "tableWrapper"}>
        <table>
          <thead>
            <tr>
              <th>Name</th>
              <th>Email</th>
              <th>Specialty</th>
              <th>Qualification</th>
              <th>Phone</th>
              <th>Status</th>
              <th className={styles.actions ?? "actions"}>Action</th>
            </tr>
          </thead>
          <tbody>
            {counsellors.length === 0 ? (
              <tr>
                <td colSpan={7}>No counsellors yet. Add one above.</td>
              </tr>
            ) : (
              counsellors.map((c) => (
                <tr key={c.id}>
                  <td>{c.name ?? "—"}</td>
                  <td>{c.email ?? "—"}</td>
                  <td>{c.specialty ?? "—"}</td>
                  <td>{c.qualification ?? "—"}</td>
                  <td>{c.phone ?? "—"}</td>
                  <td>
                    <span className={styles.badge ?? "badge"}>
                      {c.active ? "Active" : "Inactive"}
                    </span>
                  </td>
                  <td className={styles.actions ?? "actions"}>
                    <Button
                      type="button"
                      variant="outline"
                      onClick={() => handleDeactivate(c.id)}
                      disabled={!c.active}
                    >
                      {c.active ? "Deactivate" : "Already inactive"}
                    </Button>
                  </td>
                </tr>
              ))
            )}
          </tbody>
        </table>
      </div>
    </div>
  );
}
