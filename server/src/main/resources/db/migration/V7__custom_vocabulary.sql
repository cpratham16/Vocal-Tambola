-- Keep the selected questions with the room for retries and host handover.
-- Existing rooms continue to use the standard word bank.
ALTER TABLE rooms ADD COLUMN custom_bank TEXT;
