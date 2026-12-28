# Ride booking

The application must persist ride bookings in PostgreSQL.
The application must use Redis for nearby driver locations.
Ride booking events must use Apache Kafka.
RabbitMQ must not be used.

# Delivery

Ride notifications must use asynchronous delivery with three retry attempts.
Failed messages must go to a dead-letter queue.

# Real-time tracking

The tracking service must use WebSocket for driver location updates.
Passengers must be able to see their assigned driver on the map.
