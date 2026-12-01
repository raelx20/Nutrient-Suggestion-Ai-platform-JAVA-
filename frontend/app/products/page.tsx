"use client";

import { useEffect, useState } from "react";
import Link from "next/link";
import { productsApi } from "@/lib/api";
import { ProductCard } from "@/components/products";
import { EmptyState, LoadingSkeleton } from "@/components/common";
import type { ProductResponse } from "@/types";
import styles from "./page.module.css";

export default function ProductListPage({
  searchParams,
}: {
  searchParams: { category?: string; age_group?: string; q?: string; page?: string; size?: string };
}) {
  const [products, setProducts] = useState<ProductResponse[]>([]);
  const [isLoading, setIsLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let cancelled = false;
    async function load() {
      setIsLoading(true);
      setError(null);
      try {
        const data = await productsApi.list({
          category: searchParams.category ?? undefined,
          age_group: searchParams.age_group ?? undefined,
          q: searchParams.q ?? undefined,
          page: searchParams.page ? Number(searchParams.page) : undefined,
          size: searchParams.size ? Number(searchParams.size) : undefined,
        });
        if (!cancelled) setProducts(data);
      } catch {
        if (!cancelled) {
          setError("Unable to load products. Please try again.");
        }
      } finally {
        if (!cancelled) setIsLoading(false);
      }
    }
    load();
    return () => {
      cancelled = true;
    };
  }, [searchParams.category, searchParams.age_group, searchParams.q, searchParams.page, searchParams.size]);

  if (isLoading) {
    return (
      <div className={styles.page}>
        <h1 className={styles.heading}>Products</h1>
        <div className={styles.skeletonList}>
          {[1, 2, 3].map((i) => (
            <LoadingSkeleton key={i} variant="card" width={420} height={320} />
          ))}
        </div>
      </div>
    );
  }

  if (error) {
    return (
      <div className={styles.page}>
        <h1 className={styles.heading}>Products</h1>
        <EmptyState title="Unable to load products" description={error} />
      </div>
    );
  }

  if (products.length === 0) {
    return (
      <div className={styles.page}>
        <h1 className={styles.heading}>Products</h1>
        <EmptyState
          title="No products found"
          description="We couldn't find any products matching your filters."
          action={
            <Link href="/products" className={styles.link}>
              Clear filters
            </Link>
          }
        />
      </div>
    );
  }

  return (
    <div className={styles.page}>
      <h1 className={styles.heading}>Recommended Products</h1>
      <div className={styles.grid}>
        {products.map((product) => (
          <Link key={product.id} href={`/products/${product.id}`}>
            <ProductCard product={product} />
          </Link>
        ))}
      </div>
    </div>
  );
}
