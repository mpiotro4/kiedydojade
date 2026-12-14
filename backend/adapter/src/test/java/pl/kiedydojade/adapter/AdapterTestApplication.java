package pl.kiedydojade.adapter;

import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * The Spring Boot configuration the adapter's slice tests ({@code @WebMvcTest}) start from. The real one,
 * {@code KiedyApplication}, lives in the app module, which depends on this one.
 */
@SpringBootApplication
class AdapterTestApplication {}
