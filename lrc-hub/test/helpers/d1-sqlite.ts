/**
 * A D1 binding over Node's built-in SQLite, with the real migration applied. Only the transport is
 * replaced: every SQL statement the Worker issues runs unchanged against a real SQLite engine.
 */
import { DatabaseSync, type SQLInputValue, type StatementSync } from 'node:sqlite';
import { readFileSync } from 'node:fs';
import type { D1Database, D1PreparedStatement, D1Result } from '../../src/d1.ts';

const MIGRATION = new URL('../../migrations/0001_init.sql', import.meta.url);

class Statement implements D1PreparedStatement {
    readonly db: DatabaseSync;
    readonly sql: string;
    readonly values: SQLInputValue[];

    constructor(db: DatabaseSync, sql: string, values: SQLInputValue[]) {
        this.db = db;
        this.sql = sql;
        this.values = values;
    }

    bind(...values: unknown[]): D1PreparedStatement {
        for (const value of values) {
            if (value === undefined) throw new Error('D1_TYPE_ERROR: undefined cannot be bound');
        }
        return new Statement(this.db, this.sql, values as SQLInputValue[]);
    }

    private statement(): StatementSync {
        return this.db.prepare(this.sql);
    }

    async first<T = Record<string, unknown>>(): Promise<T | null> {
        const row = this.statement().get(...this.values);
        return (row ? { ...row } : null) as T | null;
    }

    async all<T = Record<string, unknown>>(): Promise<D1Result<T>> {
        const rows = this.statement().all(...this.values).map((row) => ({ ...row }));
        return { results: rows as T[], success: true, meta: {} };
    }

    async run(): Promise<D1Result> {
        return this.runSync();
    }

    runSync(): D1Result {
        const info = this.statement().run(...this.values);
        return { results: [], success: true, meta: { changes: Number(info.changes), last_row_id: Number(info.lastInsertRowid) } };
    }
}

export class SqliteD1 implements D1Database {
    readonly raw: DatabaseSync;

    constructor() {
        this.raw = new DatabaseSync(':memory:');
        // D1 enforces foreign keys; so does the test database.
        this.raw.exec('PRAGMA foreign_keys = ON;');
        this.raw.exec(readFileSync(MIGRATION, 'utf8'));
    }

    prepare(query: string): D1PreparedStatement {
        return new Statement(this.raw, query, []);
    }

    async batch(statements: D1PreparedStatement[]): Promise<D1Result[]> {
        this.raw.exec('BEGIN');
        try {
            const results = statements.map((s) => (s as Statement).runSync());
            this.raw.exec('COMMIT');
            return results;
        } catch (error) {
            this.raw.exec('ROLLBACK');
            throw error;
        }
    }

    /** Direct read for assertions about committed state. */
    row<T = Record<string, unknown>>(sql: string, ...values: SQLInputValue[]): T | undefined {
        const row = this.raw.prepare(sql).get(...values);
        return (row ? { ...row } : undefined) as T | undefined;
    }

    rows<T = Record<string, unknown>>(sql: string, ...values: SQLInputValue[]): T[] {
        return this.raw.prepare(sql).all(...values).map((row) => ({ ...row })) as T[];
    }
}
