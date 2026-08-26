import random
import time


class BaseScraper:

    def __init__(
        self,
        min_delay=1.5,
        max_delay=3.0
    ):

        self.min_delay = min_delay
        self.max_delay = max_delay

    def random_delay(self):

        delay = random.uniform(
            self.min_delay,
            self.max_delay
        )

        print(
            f"Waiting {delay:.2f} seconds..."
        )

        time.sleep(delay)