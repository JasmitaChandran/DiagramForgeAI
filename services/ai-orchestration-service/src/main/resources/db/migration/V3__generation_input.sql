-- Prompts stay in the owner database, never in RabbitMQ or the outbox.
ALTER TABLE ai.jobs ADD COLUMN prompt varchar(4000);
