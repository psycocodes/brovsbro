ALTER TYPE "public"."result_source" ADD VALUE 'SHARE_INTENT';--> statement-breakpoint
ALTER TABLE "results" ADD COLUMN "game_day" date NOT NULL;--> statement-breakpoint
ALTER TABLE "results" ADD COLUMN "normalized_score" integer DEFAULT 0 NOT NULL;--> statement-breakpoint
CREATE INDEX "results_user_game_day_idx" ON "results" USING btree ("user_id","game_day");