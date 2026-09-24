<?php

namespace Tests\Feature;

use Tests\TestCase;

class ExampleTest extends TestCase
{
    public function test_current_legacy_home_requires_authentication(): void
    {
        $response = $this->get('/');

        $response->assertRedirect('/giris');
    }
}
