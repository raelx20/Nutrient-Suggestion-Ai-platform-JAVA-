"use client";

import { AwaitingBackend } from "@/components/admin";
import styles from "./page.module.css";

export default function AdminDashboardPage() {
  return (
    <div className={styles.page}>
      <AwaitingBackend
        endpoint="GET /api/v1/admin/dashboard/metrics"
        description="The dashboard will show live metrics (users, assessments, recommendations, sales) once this endpoint is implemented in the backend."
      />
    </div>
  );
}
