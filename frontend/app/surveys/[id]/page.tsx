"use client";

import { useEffect, useState } from "react";
import Link from "next/link";
import { surveysApi } from "@/lib/api";
import type { SurveyResponseDTO } from "@/types";
import { Button } from "@/components/common";
import { EmptyState, LoadingSkeleton } from "@/components/common";
import styles from "./page.module.css";

export default function SurveyPage({
  params,
}: {
  params: { id: string };
}) {
  const [survey, setSurvey] = useState<SurveyResponseDTO | null>(null);
  const [isLoading, setIsLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [submitted, setSubmitted] = useState(false);
  const [submitting, setSubmitting] = useState(false);

  const [answers, setAnswers] = useState<Map<string, unknown>>(new Map());

  useEffect(() => {
    let cancelled = false;
    async function load() {
      setIsLoading(true);
      setError(null);
      try {
        const data = await surveysApi.detail(params.id);
        if (!cancelled) setSurvey(data);
      } catch {
        if (!cancelled) {
          setError(
            "Unable to load this survey. It may no longer be available."
          );
        }
      } finally {
        if (!cancelled) setIsLoading(false);
      }
    }
    load();
    return () => {
      cancelled = true;
    };
  }, [params.id]);

  const handleAnswerChange = (questionId: string, value: unknown) => {
    setAnswers((prev) => {
      const next = new Map(prev);
      next.set(questionId, value);
      return next;
    });
  };

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setSubmitting(true);
    try {
      const request = {
        answers: Array.from(answers.entries()).map(([questionId, value]) => ({
          questionId,
          value,
        })),
      };
      await surveysApi.respond(params.id, request);
      setSubmitted(true);
    } catch {
      setError("Failed to submit your response. Please try again.");
    } finally {
      setSubmitting(false);
    }
  };

  if (isLoading) {
    return (
      <div className={styles.page}>
        <h1 className={styles.heading}>Survey</h1>
        <div className={styles.skeletonList}>
          <LoadingSkeleton variant="card" width={420} height={320} />
        </div>
      </div>
    );
  }

  if (error) {
    return (
      <div className={styles.page}>
        <h1 className={styles.heading}>Survey</h1>
        <EmptyState title="Unable to load survey" description={error} />
      </div>
    );
  }

  if (submitted) {
    return (
      <div className={styles.page}>
        <h1 className={styles.heading}>Thank You!</h1>
        <p className={styles.submittedText}>
          Your survey response has been recorded. Thank you for your feedback.
        </p>
        <Link href="/chat" className={styles.link}>
          ← Return to chat
        </Link>
      </div>
    );
  }

  if (!survey) {
    return (
      <div className={styles.page}>
        <h1 className={styles.heading}>Survey</h1>
        <EmptyState title="Survey not found" />
      </div>
    );
  }

  return (
    <div className={styles.page}>
      <Link href="/chat" className={styles.back}>
        ← Back to chat
      </Link>
      <h1 className={styles.heading}>{survey.title}</h1>
      {survey.description && (
        <p className={styles.description}>{survey.description}</p>
      )}
      <form onSubmit={handleSubmit} className={styles.form}>
        {survey.questions.map((q) => (
          <div key={q.id} className={styles.questionBlock}>
            <label className={styles.questionLabel}>
              {q.questionText}
              {q.required && " *"}
            </label>
            {q.questionType === "boolean" && (
              <div className={styles.booleanOptions}>
                <label className={styles.optionLabel}>
                  <input
                    type="radio"
                    name={q.id}
                    value="true"
                    checked={answers.get(q.id) === true}
                    onChange={() => handleAnswerChange(q.id, true)}
                  />
                  Yes
                </label>
                <label className={styles.optionLabel}>
                  <input
                    type="radio"
                    name={q.id}
                    value="false"
                    checked={answers.get(q.id) === false}
                    onChange={() => handleAnswerChange(q.id, false)}
                  />
                  No
                </label>
              </div>
            )}
            {q.questionType === "select" && (
              <select
                name={q.id}
                value={(answers.get(q.id) ?? "") as string}
                onChange={(ev) =>
                  handleAnswerChange(q.id, ev.target.value)
                }
                className={styles.select}
              >
                <option value="">Select an option</option>
                {q.options?.map((opt) => (
                  <option key={opt} value={opt}>
                    {opt}
                  </option>
                ))}
              </select>
            )}
            {q.questionType === "text" && (
              <input
                type="text"
                name={q.id}
                value={(answers.get(q.id) ?? "") as string}
                onChange={(ev) =>
                  handleAnswerChange(q.id, ev.target.value)
                }
                className={styles.textInput}
                placeholder="Your answer"
              />
            )}
          </div>
        ))}
        <Button type="submit" disabled={submitting}>
          {submitting ? "Submitting…" : "Submit Response"}
        </Button>
      </form>
    </div>
  );
}
