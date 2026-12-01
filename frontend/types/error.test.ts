import { describe, expect, it } from "vitest";
import { errorCode, errorDetails, errorMessage, errorStatus } from "@/types/error";

describe("RFC 9457 error parsing", () => {
  it("extracts code from type URI", () => {
    const body = {
      type: "https://api.vitaledge.local/probs/not_found",
      title: "Not found",
      status: 404,
      detail: "The requested resource does not exist.",
      instance: "/api/v1/products/000",
      errors: [],
    };
    expect(errorCode(body)).toBe("not_found");
    expect(errorStatus(body)).toBe(404);
    expect(errorMessage(body)).toBe("The requested resource does not exist.");
    expect(errorDetails(body)).toEqual([]);
  });

  it("extracts validation details", () => {
    const body = {
      type: "https://api.vitaledge.local/probs/validation_error",
      title: "Validation failed",
      status: 400,
      detail: "One or more request fields are invalid.",
      instance: "/api/v1/assessments/123/answers",
      errors: [
        { field: "weight_kg", message: "Must be between 2 and 300", code: "OUT_OF_RANGE" },
      ],
    };
    expect(errorCode(body)).toBe("validation_error");
    expect(errorStatus(body)).toBe(400);
    expect(errorDetails(body)).toEqual([
      { field: "weight_kg", message: "Must be between 2 and 300", code: "OUT_OF_RANGE" },
    ]);
  });

  it("handles missing fields gracefully", () => {
    const body = {};
    expect(errorCode(body)).toBe("unknown_error");
    expect(errorStatus(body)).toBe(0);
    expect(errorMessage(body)).toBe("An unexpected error occurred.");
    expect(errorDetails(body)).toEqual([]);
  });
});
