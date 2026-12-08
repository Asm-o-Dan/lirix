/**
 * The part of the Cloudflare D1 binding this Worker uses. Declared here instead of pulling
 * `@cloudflare/workers-types`, so the tests can run the same code against `node:sqlite`.
 */
export interface D1Meta {
    changes?: number;
    last_row_id?: number;
}

export interface D1Result<T = Record<string, unknown>> {
    results: T[];
    success: boolean;
    meta: D1Meta;
}

export interface D1PreparedStatement {
    bind(...values: unknown[]): D1PreparedStatement;
    first<T = Record<string, unknown>>(): Promise<T | null>;
    all<T = Record<string, unknown>>(): Promise<D1Result<T>>;
    run(): Promise<D1Result>;
}

export interface D1Database {
    prepare(query: string): D1PreparedStatement;
    /** Runs the statements in one transaction, like D1. */
    batch(statements: D1PreparedStatement[]): Promise<D1Result[]>;
}
